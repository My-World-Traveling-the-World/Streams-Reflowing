package dev.streamsreflowing.compat.streamscontrol;

import dev.streamsreflowing.core.river.RiverFlowField;
import dev.streamsreflowing.core.terrain.CachingTerrainSampler;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import dev.streamsreflowing.worldgen.compat.RTFBridge;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import static org.junit.jupiter.api.Assertions.*;

/** 使用正式匿名采样器构造函数，离线验证上下文与包装链，不建立世界或启动 OpenCL。 */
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
                                           TerrainSampler nativeHeight, RTFBridge.Handle rtf)
            throws Exception {
        Constructor<?> constructor = Class.forName(
                "dev.streamsreflowing.worldgen.StreamsWorldgen$1").getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        Class<?>[] types = constructor.getParameterTypes();
        Object[] arguments = new Object[types.length];
        int terrainIndex = 0;
        for (int index = 0; index < types.length; index++) {
            Class<?> type = types[index];
            if (type == boolean.class) arguments[index] = index == 0;
            else if (type == int.class) arguments[index] = 0;
            else if (type == TerrainSampler.class) arguments[index] = terrainIndex++ == 0 ? land : nativeHeight;
            else if (type == ServerLevel.class) arguments[index] = level;
            else if (type == RTFBridge.Handle.class) arguments[index] = rtf;
            else if (type == RiverFlowField.BiomeClass.class) {
                arguments[index] = (RiverFlowField.BiomeClass) (x, z) -> x < 0 ? 2 : 0;
            } else if (type == ArrayList.class) arguments[index] = new ArrayList<>();
            else if (type == HashSet.class) arguments[index] = new HashSet<>();
        }
        return (TerrainSampler) constructor.newInstance(arguments);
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
