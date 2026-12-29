package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.SanctuaryAreas;
import dev.streamsreflowing.core.cache.NetworkStore;
import dev.streamsreflowing.core.compose.ColumnPlan;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.river.Lake;
import dev.streamsreflowing.core.river.NetworkTracer;
import dev.streamsreflowing.core.river.RiverNetwork;
import dev.streamsreflowing.flow.RawFlowTileStore;
import dev.streamsreflowing.flow.RawFlowTiles;
import dev.streamsreflowing.flow.StreamFlowGrid;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class FeaturePlacementTest {
    private final List<BlockPos> reads = new ArrayList<>();
    private final List<BlockPos> writes = new ArrayList<>();
    private int biomeReads;

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void lateCarvesCannotSeedOrOverwriteTheNextWorldsFlow(@TempDir Path directory) {
        var old = new RiverEngine(41, StreamsConfig.defaults(), (x, z) -> fail("已有河床断面"));
        var current = new RiverEngine(42, StreamsConfig.defaults(), (x, z) -> fail("已有河床断面"));
        try {
            RawFlowTileStore.initStore(directory.resolve("old"), 41L);
            var oldPlans = channelAt(65);
            // 两个区块都已算完断面，分别在旧世界关闭后、新世界写入后才提交。
            old.close();
            StreamFlowGrid.clear();
            RawFlowTileStore.close();
            RawFlowTiles.clear();
            RiverCarverFeature.cacheCarvedFlow(old, 0, 0, oldPlans);

            Path next = directory.resolve("current");
            RawFlowTileStore.initStore(next, 42L);
            var currentPlans = channelAt(81);
            StreamFlowGrid.invalidateArea(1024, 1024, 16);
            RiverCarverFeature.cacheCarvedFlow(current, -16, 32, currentPlans);
            RiverCarverFeature.cacheCarvedFlow(old, -16, 32, oldPlans);
            var gap = RawFlowTiles.get(0, 0);
            var memory = RawFlowTiles.get(-1, 2);
            RawFlowTileStore.close();
            RawFlowTiles.clear();
            RawFlowTileStore.initStore(next, 42L);
            assertAll(
                    () -> assertNull(gap, "换档间隙不能留下旧流向"),
                    () -> assertEquals(81, memory.surfaceY()[0], "内存应保留新世界水位"),
                    () -> assertEquals(81, RawFlowTiles.get(-1, 2).surfaceY()[0], "重开应保留新世界水位"));
        } finally {
            old.close();
            current.close();
            StreamFlowGrid.clear();
            RawFlowTileStore.close();
            RawFlowTiles.clear();
        }
    }

    private static ColumnPlan[] channelAt(int waterY) {
        var plans = new ColumnPlan[256];
        plans[0] = new ColumnPlan(true, true, waterY, waterY - 3, 0, 0, 2, waterY,
                0, 1, 0, false, false, 0, 1, 0, 50);
        return plans;
    }

    @Test void loweredWaterReturnsToItsColumnAfterProbingSupportAcrossTheCityBoundary() {
        var city = SanctuaryAreas.Circle.fromBounds(new int[]{0, 0, 1024, 16});
        var target = new BlockPos(128, 65, 1016);
        assertFalse(city.contains(target.getX(), target.getZ()));
        assertTrue(city.contains(target.west().getX(), target.west().getZ()));
        assertTrue(city.contains(target.north().getX(), target.north().getZ()));
        var cursor = new BlockPos.MutableBlockPos();
        for (var support : List.of(target.below(), target.east(), target.west(), target.south(), target.north())) {
            writes.clear();
            var world = world(65, pos -> (support.equals(pos) ? Blocks.STONE : Blocks.AIR).defaultBlockState());
            RiverCarverFeature.fillLoweredSurface(world, cursor, 128, 65, 1016, -63, Blocks.WATER.defaultBlockState());
            assertEquals(List.of(target), writes, "support " + support);
        }
    }

    @Test void loweredWaterSkipsOccupiedAndUnsupportedTargets() {
        var cursor = new BlockPos.MutableBlockPos();
        for (var block : List.of(Blocks.STONE, Blocks.WATER, Blocks.AIR)) {
            var world = world(65, pos -> block.defaultBlockState());
            RiverCarverFeature.fillLoweredSurface(world, cursor, -16, 65, -1, -63, Blocks.WATER.defaultBlockState());
        }
        assertTrue(writes.isEmpty());
    }

    @Test void onlyChannelsBeyondTheOutletLimitSkipTheLakeScan() {
        var config = StreamsConfig.defaults();
        var lake = new Lake(-20, 0, 1, 0, 0, 1, 1, new long[]{1L});
        var loads = new ArrayList<PlateKey>();
        var engine = new RiverEngine(41, config, (x, z) -> fail("应直接恢复湖网"));
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey key) {
                loads.add(key);
                return NetworkTracer.assemble(key, List.of(), List.of(lake), config);
            }
            @Override public void save(PlateKey key, RiverNetwork network) { fail("无需重存"); }
        });
        try {
            assertEquals(Integer.MIN_VALUE,
                    RiverCarverFeature.nearbyChannelLakeLevel(engine, 0, 0, -63, 319, Math.nextUp(24.0)));
            assertTrue(loads.isEmpty());
            assertEquals(-20, RiverCarverFeature.nearbyChannelLakeLevel(engine, 0, 0, -63, 319, 24.0));
            assertFalse(loads.isEmpty());
            assertEquals(-20, RiverCarverFeature.nearbyLakeLevel(engine, 0, 0, -63, 319));
        } finally {
            engine.close();
        }
    }

    @Test void groundSamplesEachBlockOnceAndPreservesFillAndSurfaceFallbacks() {
        var tops = List.of(Blocks.AIR, Blocks.WATER, Blocks.SHORT_GRASS, Blocks.GRASS_BLOCK);
        var bases = List.of(Blocks.STONE, Blocks.AIR, Blocks.WATER, Blocks.DIRT);
        var world = world(65, pos -> (pos.getY() == 64
                ? tops.get(pos.getX() & 3) : bases.get(pos.getZ() & 3)).defaultBlockState());
        int[] heights = new int[256];
        BlockState[] fill = new BlockState[256];
        BlockState[] surface = new BlockState[256];
        for (int minY : List.of(-63, 64)) {
            reads.clear();
            RiverCarverFeature.sampleGround(world, -32, -16, minY, heights, fill, surface);
            assertEquals(minY == 64 ? 256 : 512, reads.size());
            assertEquals(reads.size(), reads.stream().distinct().count());
            for (int i = 0; i < 256; i++) {
                var top = tops.get((i >> 4) & 3);
                var base = bases.get(i & 3);
                boolean fallback = minY == 64 || base == Blocks.AIR || base == Blocks.WATER;
                assertEquals(64, heights[i]);
                assertSame((fallback ? top : base).defaultBlockState(), fill[i]);
                assertSame(top == Blocks.GRASS_BLOCK ? top.defaultBlockState() : null, surface[i]);
            }
        }
    }

    @Test void grassRechecksAirOnlyAfterAttemptingAnotherFeature() {
        var feature = new StreamVegetationFeature(NoneFeatureConfiguration.CODEC);
        var cursor = new BlockPos.MutableBlockPos();
        var target = new BlockPos(-16, 65, -1);
        var random = (RandomSource) Proxy.newProxyInstance(RandomSource.class.getClassLoader(),
                new Class<?>[]{RandomSource.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("nextFloat")) throw new AssertionError(method);
                    return 0.0f;
                });
        var world = world(65, pos -> Blocks.AIR.defaultBlockState());
        assertFalse(feature.plantBank(world, null, random, cursor, -16, -1, 0, 1));
        assertEquals(List.of(target), reads);
        assertEquals(1, biomeReads);

        reads.clear();
        var changed = world(65, pos -> pos.equals(target) && reads.size() > 1
                ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        assertFalse(feature.plantBank(changed, null, random, cursor, -16, -1, 0, 2));
        assertEquals(List.of(target, target.below(), target), reads);
        assertEquals(1, biomeReads);
        assertTrue(writes.isEmpty());
    }

    @Test void bankPlantsNeedRoomForEveryBlockBelowTheExclusiveBuildLimit() {
        var world = world(320, pos -> Blocks.AIR.defaultBlockState());
        var cursor = new BlockPos.MutableBlockPos();
        assertFalse(StreamVegetationFeature.findBankAir(world, cursor, 0, 0));
        assertFalse(StreamVegetationFeature.placeTallGrass(world, new BlockPos(0, 319, 0)));
        assertTrue(reads.isEmpty());
        assertTrue(writes.isEmpty());
        assertTrue(StreamVegetationFeature.findBankAir(world(319, pos -> Blocks.AIR.defaultBlockState()), cursor, 0, 0));
        assertEquals(new BlockPos(0, 319, 0), cursor);
    }

    private WorldGenLevel world(int height, Function<BlockPos, BlockState> stateAt) {
        return (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),
                new Class<?>[]{WorldGenLevel.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getHeight" -> {
                        assertSame(Heightmap.Types.OCEAN_FLOOR_WG, args[0]);
                        yield height;
                    }
                    case "getMaxBuildHeight" -> 320;
                    case "getBlockState" -> {
                        var pos = ((BlockPos) args[0]).immutable();
                        reads.add(pos);
                        yield stateAt.apply(pos);
                    }
                    case "setBlock" -> {
                        writes.add(((BlockPos) args[0]).immutable());
                        assertSame(Blocks.WATER.defaultBlockState(), args[1]);
                        yield true;
                    }
                    case "getBiome" -> {
                        biomeReads++;
                        yield Proxy.newProxyInstance(Holder.class.getClassLoader(), new Class<?>[]{Holder.class},
                                (holder, query, values) -> {
                                    if (!query.getName().equals("is")) throw new AssertionError(query);
                                    return StreamsWorldgen.NO_BANK_GRASS.equals(values[0]);
                                });
                    }
                    default -> throw new AssertionError(method);
                });
    }
}
