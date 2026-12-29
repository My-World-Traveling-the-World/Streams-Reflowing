package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.SanctuaryAreas;
import dev.streamsreflowing.core.SanctuaryAreas.Circle;
import dev.streamsreflowing.fabric.StreamsConfigFabric;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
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
        List<BlockPos> reads = new ArrayList<>();
        var checks = new StreamBiomeBlacklist.ChunkChecks(noiseWorld(reads, cell -> city));
        assertFalse(checks.isBlocked(CITY, 1, 63, 1024));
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
                assertTrue(checks.isBlocked(CITY, 1, 63, 1024), rule);
            }
        } finally {
            config.set(null, saved);
        }
        assertFalse(StreamBiomeBlacklist.isBlocked(city, CITY, 1, 1024));
        assertFalse(checks.isBlocked(CITY, 1, 63, 1024));
        assertEquals(1, reads.size());
    }

    @Test void cachedNoiseMatchesDirectColumnChecksOnFlatAndSlopingNegativeChunks() {
        var city = tagged("ac_nailong_1:erdtree_sanctuary_transition");
        var other = tagged("other:protected");
        Function<BlockPos, Holder<Biome>> sample = cell ->
                ((cell.getX() + cell.getY() + cell.getZ()) & 1) == 0 ? city : other;
        for (int slope : List.of(0, 1)) {
            List<BlockPos> directReads = new ArrayList<>();
            List<BlockPos> cachedReads = new ArrayList<>();
            var direct = noiseWorld(directReads, sample);
            var checks = new StreamBiomeBlacklist.ChunkChecks(noiseWorld(cachedReads, sample));
            for (int x = -16; x < 0; x++) {
                for (int z = -1040; z < -1024; z++) {
                    int y = 63 + slope * ((x & 15) + (z & 15));
                    var biome = direct.getUncachedNoiseBiome(x >> 2, y >> 2, z >> 2);
                    assertEquals(StreamBiomeBlacklist.isBlocked(biome, CITY, x, z), checks.isBlocked(CITY, x, y, z));
                }
            }
            assertEquals(256, directReads.size());
            assertEquals(slope == 0 ? 16 : 80, cachedReads.size());
        }
    }

    @Test void sharedBiomeKeepsExactColumnsAndInvalidatesOnHeightOrChunkChanges() {
        var city = tagged("ac_nailong_1:erdtree_sanctuary_transition");
        var tree = tagged("plaincraft_erdtree_sanctuary:erdtree_sanctuary_core");
        var both = new SanctuaryAreas(new Circle(16384, -5120, 2600, true), CITY.city());
        List<BlockPos> reads = new ArrayList<>();
        var checks = new StreamBiomeBlacklist.ChunkChecks(noiseWorld(reads, cell -> cell.getY() < 0 ? tree : city));
        for (int x = -544; x < -528; x++) {
            for (int z = -880; z < -864; z++) assertTrue(checks.isBlocked(both, x, 63, z));
        }
        assertTrue(checks.isBlocked(both, 16384 - 1392, 63, -5120 - 2208));
        assertTrue(reads.isEmpty());
        assertFalse(checks.isBlocked(CITY, 1, 63, 1024));
        assertTrue(checks.isBlocked(CITY, 0, 63, 1024));
        assertTrue(checks.isBlocked(SanctuaryAreas.EMPTY, 1, 63, 1024));
        assertTrue(checks.isBlocked(CITY, 1, -1, 1024));
        assertFalse(checks.isBlocked(both, 1, -1, 1024));
        assertFalse(checks.isBlocked(both, 1, 6000, 1024));
        assertFalse(checks.isBlocked(both, 17, 6000, 1024));
        assertEquals(List.of(new BlockPos(0, 15, 256), new BlockPos(0, -1, 256),
                new BlockPos(0, 1500, 256), new BlockPos(4, 1500, 256)), reads);
    }

    private static WorldGenLevel noiseWorld(List<BlockPos> reads, Function<BlockPos, Holder<Biome>> sample) {
        return (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),
                new Class<?>[]{WorldGenLevel.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("getUncachedNoiseBiome")) throw new AssertionError(method);
                    var cell = new BlockPos((int) args[0], (int) args[1], (int) args[2]);
                    reads.add(cell);
                    return sample.apply(cell);
                });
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
