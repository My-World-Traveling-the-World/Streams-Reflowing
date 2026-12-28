package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.SanctuaryAreas;
import dev.streamsreflowing.core.SanctuaryAreas.Circle;
import dev.streamsreflowing.fabric.StreamsConfigFabric;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SanctuaryProtectionTest {
    private static final SanctuaryAreas CITY = new SanctuaryAreas(null, Circle.fromBounds(new int[]{0, 0, 1024, 16}));

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void snapshotCoversTheRealNegativeCornerAndKeepsTheCircleInAnEmptyChunk() {
        assertTrue(CITY.contains(-544, -880));
        assertFalse(Circle.fromBounds(new int[]{0, 0, 1024}).contains(-544, -880));
        assertTrue(CITY.contains(128, 1015));
        assertFalse(CITY.contains(128, 1016));
        assertTrue(CITY.intersects(128, 1012, 131, 1015));
        assertFalse(CITY.intersects(128, 1016, 131, 1019));
        assertTrue(CITY.intersects(-544, -880, -541, -877));
        assertFalse(CITY.contains(1, 1024));
        assertTrue(CITY.intersects(0, 1024, 3, 1027));
        var tree = Circle.fromBounds(new int[]{16384, -5120, 2600, 16});
        assertTrue(tree.contains(16384 - 1392, -5120 - 2208));
        assertFalse(tree.contains(16384 + 4, -5120 + 2600));
        assertNull(Circle.fromBounds(new int[]{0, 0, 1024, 8}));
        assertNull(Circle.fromBounds(new int[]{0, 0, -1}));
        assertNull(Circle.fromBounds(new int[]{0, 0}));
    }

    @Test void preciseBoundsReplaceOnlyTheirOwnBuiltinBiomeTag() throws Exception {
        var city = tagged("ac_nailong_1:erdtree_sanctuary_transition");
        assertTrue(StreamBiomeBlacklist.isBlocked(city));
        assertTrue(StreamBiomeBlacklist.isBlocked(city, CITY, 0, 1024));
        assertFalse(StreamBiomeBlacklist.isBlocked(city, CITY, 1, 1024));
        assertTrue(StreamBiomeBlacklist.isBlocked(tagged("plaincraft_erdtree_sanctuary:erdtree_sanctuary"), CITY, 1, 1024));
        assertTrue(StreamBiomeBlacklist.isBlocked(tagged("ac_nailong_1:other"), CITY, 1, 1024));
        assertTrue(StreamBiomeBlacklist.isBlocked(tagged("other:erdtree_sanctuary"), CITY, 1, 1024));
        var config = StreamsConfigFabric.class.getDeclaredField("streamBiomeBlacklist");
        config.setAccessible(true);
        Object saved = config.get(null);
        try {
            for (String rule : List.of("ac_nailong_1:*", "ac_nailong_1:erdtree_sanctuary_transition",
                    "#streamsreflowing:no_streams")) {
                config.set(null, rule);
                assertTrue(StreamBiomeBlacklist.isBlocked(city, CITY, 1, 1024), rule);
            }
        } finally {
            config.set(null, saved);
        }
        assertFalse(StreamBiomeBlacklist.isBlocked(city, CITY, 1, 1024));
    }

    @SuppressWarnings("unchecked")
    private static Holder<Biome> tagged(String id) {
        var key = ResourceKey.create(Registries.BIOME, ResourceLocation.parse(id));
        return (Holder<Biome>) Proxy.newProxyInstance(Holder.class.getClassLoader(),
                new Class<?>[]{Holder.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "unwrapKey" -> Optional.of(key);
                    case "is" -> StreamBiomeBlacklist.NO_STREAMS.equals(args[0]);
                    default -> throw new AssertionError(method);
                });
    }

    @Test void delegatedBankPlantsCheckActualWritesOnEachSideOfTheBoundary() {
        List<BlockPos> writes = new ArrayList<>();
        WorldGenLevel world = (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),
                new Class<?>[]{WorldGenLevel.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("setBlock")) throw new AssertionError(method);
                    writes.add(((BlockPos) args[0]).immutable());
                    return true;
                });
        assertSame(world, BankVegetationRegion.protect(world, CITY, 4096, 4096));
        var edge = BankVegetationRegion.protect(world, CITY, 128, 1024);
        var protectedPos = new BlockPos(128, 65, 1015);
        var outside = protectedPos.south();
        assertFalse(edge.setBlock(protectedPos, Blocks.FERN.defaultBlockState(), 2));
        assertFalse(edge.removeBlock(protectedPos, false));
        assertFalse(edge.destroyBlock(protectedPos, false));
        assertTrue(edge.setBlock(outside, Blocks.FERN.defaultBlockState(), 2));
        assertEquals(List.of(outside), writes);
    }
}
