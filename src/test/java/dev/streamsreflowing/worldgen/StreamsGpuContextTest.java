package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.compat.streamscontrol.StreamsGpuTerrainSampler;
import dev.streamsreflowing.core.terrain.CachingTerrainSampler;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import dev.streamsreflowing.worldgen.compat.RTFBridge;
import java.lang.ref.WeakReference;
import java.util.Map;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import static org.junit.jupiter.api.Assertions.*;

/** 直接构造生产网格采样器，离线验证上下文与包装链。 */
class StreamsGpuContextTest {
    @BeforeAll static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void actualWorldgenSamplerSuppliesExactContextThroughCachingWrappers() throws Exception {
        ServerLevel level = token(ServerLevel.class);
        TerrainSampler nativeHeight = (x, z) -> x - z + 70;
        var source = sampler(level, nativeHeight, nativeHeight, null);
        var wrapped = new CachingTerrainSampler(new CachingTerrainSampler(source, 32), 32);
        Object context = context(wrapped);
        try {
            assertNotNull(context, "生产采样器必须提供显式上下文，不能依赖捕获字段顺序");
            assertSame(level, value(context, "level"));
            assertSame(nativeHeight, value(context, "landHeight"));
            assertSame(context, context(wrapped));
            assertEquals(source.height(-1, 7) == TerrainSampler.OCEAN_SKIP_HEIGHT,
                    ocean(context, -1, 7));
            assertTrue(ocean(context, -1, 7));
            assertFalse(ocean(context, 1, 7));
            assertEquals(64, source.height(1, 7));
            assertEquals(TerrainSampler.OCEAN_SKIP_HEIGHT, wrapped.knownGridHeight(-1, 7));
            assertTrue(Double.isNaN(wrapped.knownGridHeight(1, 7)));
            assertEquals(64, wrapped.sampleGridHeight(1, 7));
            assertEquals(64, wrapped.knownGridHeight(1, 7));
            assertEquals(1, wrapped.stats().computations());
        } finally {
            StreamsGpuTerrainSampler.close(level);
        }
    }

    @Test void alternateHeightPresetAndRtfKeepTheirOwnSamplingAuthority() throws Exception {
        ServerLevel level = token(ServerLevel.class);
        TerrainSampler nativeHeight = (x, z) -> 70;
        TerrainSampler alternate = (x, z) -> 30;
        assertNull(context(sampler(level, alternate, nativeHeight, null)));
        assertNull(context(sampler(level, nativeHeight, nativeHeight, token(RTFBridge.Handle.class))));
    }

    @Test void correctedSamplerCannotExposeItsNestedNativeHeightByAccident() throws Exception {
        TerrainSampler nativeHeight = (x, z) -> 70;
        var source = sampler(token(ServerLevel.class), nativeHeight, nativeHeight, null);
        TerrainSampler corrected = (x, z) -> source.height(x, z) + 9;
        assertEquals(79, corrected.height(2, 3));
        assertNull(context(new CachingTerrainSampler(corrected, 32)));
    }

    @Test void batchSkipsOceanAndPreservesOrderAndUnusedTail() {
        TerrainSampler land = (x, z) -> {
            if (x < 0) fail("海洋列不应送入陆地采样器");
            return x - z;
        };
        var source = sampler(null, land, land, null);
        var heights = new double[]{0, 0, 0, 99};
        source.heightsBatch(new int[]{3, -1, 2}, new int[]{3, 0, 7}, heights, 3);
        assertArrayEquals(new double[]{0, TerrainSampler.OCEAN_SKIP_HEIGHT, -5, 99}, heights);
    }

    @Test void closingWorldReleasesItsCachedContextsAndKeepsOtherWorld() throws Exception {
        ServerLevel first = token(ServerLevel.class);
        ServerLevel second = token(ServerLevel.class);
        TerrainSampler nativeHeight = (x, z) -> 70;
        var firstSampler = sampler(first, nativeHeight, nativeHeight, null);
        var secondSampler = sampler(second, nativeHeight, nativeHeight, null);
        assertNotNull(context(firstSampler));
        Object secondContext = context(secondSampler);
        assertNotNull(secondContext);
        var field = StreamsGpuTerrainSampler.class.getDeclaredField("CONTEXTS");
        field.setAccessible(true);
        var contexts = (Map<?, ?>) field.get(null);
        try {
            StreamsGpuTerrainSampler.close(first);
            assertFalse(contexts.containsKey(firstSampler));
            assertTrue(contexts.containsKey(secondSampler));
            assertSame(secondContext, ((WeakReference<?>) contexts.get(secondSampler)).get());
        } finally {
            StreamsGpuTerrainSampler.close(second);
        }
    }

    @Test void reclaimedWeakContextCanBeResolvedAgainWithoutStaticWorldOwnership() throws Exception {
        ServerLevel level = token(ServerLevel.class);
        TerrainSampler nativeHeight = (x, z) -> 70;
        var wrapped = new CachingTerrainSampler(sampler(level, nativeHeight, nativeHeight, null), 32);
        Object original = context(wrapped);
        var field = StreamsGpuTerrainSampler.class.getDeclaredField("CONTEXTS");
        field.setAccessible(true);
        var contexts = (Map<?, ?>) field.get(null);
        try {
            var reference = assertInstanceOf(WeakReference.class, contexts.get(wrapped));
            assertSame(original, reference.get());
            reference.clear();
            Object refreshed = context(wrapped);
            assertNotNull(refreshed);
            assertNotSame(original, refreshed);
            assertSame(level, value(refreshed, "level"));
            assertSame(nativeHeight, value(refreshed, "landHeight"));
        } finally {
            StreamsGpuTerrainSampler.close(level);
        }
    }

    private static TerrainSampler sampler(ServerLevel level, TerrainSampler land,
                                          TerrainSampler nativeHeight, RTFBridge.Handle rtf) {
        return new WorldgenGridSampler(level, land, nativeHeight, true, rtf,
                (x, z) -> x < 0 ? TerrainSampler.CLASS_OCEAN : TerrainSampler.CLASS_LAND);
    }

    private static Object context(TerrainSampler sampler) throws Exception {
        var method = StreamsGpuTerrainSampler.class.getDeclaredMethod("context", TerrainSampler.class);
        method.setAccessible(true);
        return method.invoke(null, sampler);
    }

    private static Object value(Object context, String name) throws Exception {
        var method = context.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(context);
    }

    private static boolean ocean(Object context, int x, int z) throws Exception {
        var method = context.getClass().getDeclaredMethod("isOcean", int.class, int.class);
        method.setAccessible(true);
        return (boolean) method.invoke(context, x, z);
    }

    private static <T> T token(Class<T> type) throws Exception {
        // 仅提供不会调用世界方法的身份令牌，构造采样器时不会连接服务器或驱动。
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(((Unsafe) field.get(null)).allocateInstance(type));
    }
}
