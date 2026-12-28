package dev.streamsreflowing.core;

import dev.streamsreflowing.compat.streamscontrol.StreamsPrewarmConfig;
import dev.streamsreflowing.core.cache.NetworkStore;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.river.Lake;
import dev.streamsreflowing.core.river.NearestRiverIndex;
import dev.streamsreflowing.core.river.RiverNetwork;
import dev.streamsreflowing.core.river.RiverSegment;
import java.lang.reflect.Field;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 施工的湖面、近岸和区块入口都应遵守与冻结预览相同的高度上限。 */
class LakeHeightLimitTest {
    @Test void frozenLakePreviewAndConstructionHonorBothRealCircles() {
        RiverEngine engine = engineWithLake(-20);
        try {
            assertNotNull(engine.lakeAt(0, 0));
            var before = engine.peekPreview(0, 0);
            engine.setSanctuaries(new SanctuaryAreas(null, new SanctuaryAreas.Circle(1024, 0, 1024)));
            assertNull(engine.lakeAt(0, 0));
            assertNull(engine.lakeNear(0, 0, 2));
            assertEquals(Integer.MIN_VALUE, (int) (engine.vetoProbeAt(0, 0) >> 32));
            assertFalse(engine.peekPreview(0, 0).column(0, 0).present());
            assertTrue(before.column(0, 0).present());
            engine.setSanctuaries(new SanctuaryAreas(new SanctuaryAreas.Circle(-2600, 0, 2600), null));
            assertNull(engine.lakeAt(0, 0));
            engine.setSanctuaries(SanctuaryAreas.EMPTY);
            assertEquals(-20, engine.lakeSurfaceAt(0, 0));
        } finally {
            engine.close();
        }
    }

    @Test void lakeAboveCeilingIsAbsentFromGenerationAndPreview() {
        int ceiling = StreamsPrewarmConfig.current().maxRiverPlanY();
        RiverEngine engine = engineWithLake(ceiling + 1);
        try {
            assertNull(engine.lakeAt(0, 0));
            assertNull(engine.lakeNear(0, 0, 2));
            assertEquals(Integer.MIN_VALUE, engine.lakeSurfaceAt(0, 0));
            assertFalse(engine.lakeNearChunk(0, 0, 2));
            assertFalse(engine.peekPreview(0, 0).column(0, 0).present());
        } finally {
            engine.close();
        }
    }

    @Test void lakeAtCeilingAndBelowZeroRemainsAvailable() {
        int ceiling = StreamsPrewarmConfig.current().maxRiverPlanY();
        for (int level : new int[]{ceiling, -20}) {
            RiverEngine engine = engineWithLake(level);
            try {
                Lake lake = engine.lakeAt(0, 0);
                assertNotNull(lake);
                assertEquals(level, lake.level());
                assertSame(lake, engine.lakeNear(0, 0, 2));
                assertEquals(level, engine.lakeSurfaceAt(0, 0));
                assertTrue(engine.lakeNearChunk(0, 0, 2));
                assertEquals(new RiverPreview.Column(true, level - 3, level),
                        engine.peekPreview(0, 0).column(0, 0));
            } finally {
                engine.close();
            }
        }
    }

    @Test void cachedFeatureProbeTracksHeightChangesWithoutRebuildingTheLake() throws Exception {
        Field current = StreamsPrewarmConfig.class.getDeclaredField("current");
        current.setAccessible(true);
        StreamsPrewarmConfig previous = StreamsPrewarmConfig.current();
        int lakeY = previous.maxRiverPlanY() + 1;
        RiverEngine engine = engineWithLake(lakeY);
        try {
            assertEquals(Integer.MIN_VALUE, (int) (engine.vetoProbeAt(0, 0) >> 32));
            current.set(null, withCeiling(previous, lakeY));
            assertEquals(lakeY, engine.lakeSurfaceAt(0, 0));
            assertEquals(lakeY, (int) (engine.vetoProbeAt(0, 0) >> 32));
            assertEquals(lakeY, engine.peekPreview(0, 0).column(0, 0).water());
            current.set(null, previous);
            assertNull(engine.lakeAt(0, 0));
            assertEquals(Integer.MIN_VALUE, (int) (engine.vetoProbeAt(0, 0) >> 32));
            assertFalse(engine.peekPreview(0, 0).column(0, 0).present());
        } finally {
            current.set(null, previous);
            engine.close();
        }
    }

    private static StreamsPrewarmConfig withCeiling(StreamsPrewarmConfig value, int ceiling) {
        return new StreamsPrewarmConfig(value.enabled(), value.runtimeEnabled(), value.gpuTerrainSampling(),
                value.startupRadiusChunks(), value.runtimeRadiusChunks(), value.runtimeStrideChunks(),
                value.runtimeScanIntervalTicks(), value.startupSamplerThreads(), value.runtimeSamplerThreads(),
                value.startupPlateWorkers(), ceiling);
    }

    private static RiverEngine engineWithLake(int level) {
        StreamsConfig config = StreamsConfig.defaults();
        List<RiverSegment> segments = List.of();
        Lake lake = new Lake(level, 3, 1, 0, 0, 1, 1, new long[]{1L});
        RiverEngine engine = new RiverEngine(41, config,
                (x, z) -> fail("恢复冻结湖网时不应重新采样地形"));
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey key) {
                return new RiverNetwork(key, segments,
                        new NearestRiverIndex(segments, 24, 16, 1.4), List.of(lake));
            }

            @Override public void save(PlateKey key, RiverNetwork network) {
                fail("只读湖网查询不应写盘");
            }
        });
        // 发布邻板供只读预览使用，施工查询继续经过 RiverEngine 正式入口。
        for (PlateKey key : engine.platesNear(8, 8, config.gridSpacing() + 64)) {
            engine.networkFor(key);
        }
        return engine;
    }
}
