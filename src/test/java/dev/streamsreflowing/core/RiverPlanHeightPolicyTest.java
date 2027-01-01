package dev.streamsreflowing.core;

import dev.streamsreflowing.compat.streamscontrol.StreamsPrewarmConfig;
import dev.streamsreflowing.core.cache.NetworkStore;
import dev.streamsreflowing.core.compose.ColumnPlan;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.river.NetworkTracer;
import dev.streamsreflowing.core.river.Lake;
import dev.streamsreflowing.core.river.RiverNetwork;
import dev.streamsreflowing.core.river.RiverSegment;
import dev.streamsreflowing.worldgen.StreamsWorldgen;
import java.lang.reflect.Field;
import java.util.AbstractList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.structures.BuriedTreasurePieces.BuriedTreasurePiece;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 正式计划、洞穴和结构保护共同使用可施工河道，热改不能永久缓存空计划。 */
class RiverPlanHeightPolicyTest {
    @Test void actualCityEdgeOverridesAWarmChannelAndLeavesTheNextColumnAvailable() {
        var engine = coldRiver(() -> {});
        try {
            assertTrue(engine.plan(0, 0).inChannel());
            var tree = new SanctuaryAreas.Circle(2602, 0, 2600);
            var city = new SanctuaryAreas.Circle(-1024, 0, 1024);
            engine.setSanctuaries(new SanctuaryAreas(tree, city));
            for (int x : new int[]{0, 2}) {
                assertSame(ColumnPlan.NONE, engine.plan(x, 0));
                assertSame(ColumnPlan.NONE, engine.planLean(x, 0));
                assertNull(engine.altPlan(x, 0));
                assertFalse(engine.inAnyChannel(x, 0));
                assertEquals(Integer.MIN_VALUE, (int) engine.vetoProbeAt(x, 0));
                assertFalse(engine.peekPreview(0, 0).column(x, 0).present());
            }
            assertTrue(engine.plan(1, 0).inChannel());
            assertTrue(engine.peekPreview(0, 0).column(1, 0).present());
            engine.setSanctuaries(new SanctuaryAreas(null, city));
            assertTrue(engine.plan(2, 0).inChannel());
            assertFalse(engine.inSanctuary(0, 1));
            assertTrue(engine.inSanctuary(-1024, -1024));
            assertFalse(engine.inSanctuary(-1024, -1025));
        } finally {
            engine.close();
        }
    }

    @Test void allThreeColdQueriesSkipPlateAccessOnlyBelowTheMinimumWaterLevel() throws Exception {
        Field current = currentConfig();
        var previous = StreamsPrewarmConfig.current();
        try {
            for (int limit : new int[]{1, 61, 62, 63, 140}) {
                current.set(null, withCeiling(previous, limit));
                for (int query = 0; query < 3; query++) {
                    var loads = new AtomicInteger();
                    var engine = coldRiver(loads::incrementAndGet);
                    try {
                        ColumnPlan plan = switch (query) {
                            case 0 -> engine.plan(0, 0);
                            case 1 -> engine.planLean(0, 0);
                            default -> engine.altPlan(0, 0);
                        };
                        if (limit < 62) {
                            assertSame(query == 2 ? null : ColumnPlan.NONE, plan);
                            assertEquals(0, loads.get());
                            assertEquals(0, engine.cachedPlateCount());
                        } else {
                            assertTrue(loads.get() > 0);
                            assertNotNull(plan);
                            assertTrue(plan.inChannel());
                            assertEquals(62, plan.waterSurfaceY());
                        }
                    } finally {
                        engine.close();
                    }
                }
            }
        } finally {
            current.set(null, previous);
        }
    }

    @Test void aLiveChangeWhileLoadingCannotPoisonTheEarlierCeilingsCache() throws Exception {
        var current = currentConfig();
        var previous = StreamsPrewarmConfig.current();
        var engine = coldRiver(() -> {
            try {
                current.set(null, withCeiling(previous, 1));
            } catch (IllegalAccessException failure) {
                throw new AssertionError(failure);
            }
        });
        try {
            current.set(null, withCeiling(previous, 140));
            assertSame(ColumnPlan.NONE, engine.plan(0, 0));
            assertSame(ColumnPlan.NONE, engine.plan(0, 0));
            current.set(null, withCeiling(previous, 140));
            assertTrue(engine.plan(0, 0).inChannel());
        } finally {
            current.set(null, previous);
            engine.close();
        }
    }

    private static RiverEngine coldRiver(Runnable onLoad) {
        var config = StreamsConfig.defaults();
        var engine = new RiverEngine(41, config, (x, z) -> fail("应从夹具读板"));
        var segments = List.of(new RiverSegment(-64, 0, 62, 3, 64, 0, 62, 3),
                new RiverSegment(-64, 1, 63, 3, 64, 1, 63, 3));
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey key) {
                onLoad.run();
                return NetworkTracer.assemble(key, segments, List.of(), config);
            }
            @Override public void save(PlateKey key, RiverNetwork network) { fail("夹具只读"); }
        });
        return engine;
    }

    @Test void lightweightPlanAndCaveProtectionChooseTheSamePrimaryChannelAsConstruction() throws Exception {
        Field current = currentConfig();
        StreamsPrewarmConfig previous = StreamsPrewarmConfig.current();
        RiverEngine engine = overlappingEngine();
        try {
            current.set(null, withCeiling(previous, 100));
            ColumnPlan construction = engine.plan(0, 0);
            assertTrue(construction.inChannel());
            assertEquals(77, construction.waterSurfaceY());
            ColumnPlan lightweight = engine.planLean(0, 0);
            assertAll(
                    () -> assertTrue(lightweight.inChannel(), "更近的高窄河岸不能遮掉正式施工的低宽河槽"),
                    () -> assertEquals(construction.waterSurfaceY(), lightweight.waterSurfaceY()),
                    () -> assertEquals(construction.bedY(), lightweight.bedY()),
                    () -> assertEquals(construction.width(), lightweight.width()),
                    () -> assertTrue(engine.inCorridor(0, 0), "洞穴保护必须认同一条实际施工河道"));
        } finally {
            current.set(null, previous);
            engine.close();
        }
    }

    @Test void leanQueriesReuseConstructionSectionsButKeepUncorrectedFlow() {
        var segments = List.of(new RiverSegment(-64, 0, 80, 2, 64, 0, 80, 6));
        var lakes = List.of(new Lake(79, 3, 1, -3, 0, 1, 1, new long[]{1L}));
        var lakeReads = new AtomicInteger();
        var warmed = engine(new AbstractList<Lake>() {
            @Override public int size() { return lakes.size(); }
            @Override public Lake get(int index) {
                lakeReads.incrementAndGet();
                return lakes.get(index);
            }
        }, segments);
        var cold = engine(lakes, segments);
        try {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) warmed.plan(x, z);
            }
            ColumnPlan outlet = warmed.plan(0, 0);
            assertEquals(79, outlet.waterSurfaceY());
            assertNotEquals(outlet.flowDirZ(), outlet.fluidFlowDirZ(), "变宽河段应有横向流速修正");
            assertTrue(lakeReads.getAndSet(0) > 0);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    assertEquals(cold.planLean(x, z), warmed.planLean(x, z));
                }
            }
            assertEquals(0, lakeReads.get(), "正式断面已包含湖口水位");
            assertSame(ColumnPlan.NONE, warmed.planLean(1, -31), "同一缓存槽的其他列不能借用河道");
            assertEquals(cold.planLean(0, 0), warmed.planLean(0, 0));
            assertSame(outlet, warmed.plan(0, 0));
        } finally {
            warmed.close();
            cold.close();
        }
    }

    @Test void featureVetoFindsTheConstructionChannelBehindANearerHighBank() throws Exception {
        Field current = currentConfig();
        StreamsPrewarmConfig previous = StreamsPrewarmConfig.current();
        RiverEngine engine = overlappingEngine();
        try {
            current.set(null, withCeiling(previous, 100));
            assertTrue(engine.plan(0, 0).inChannel());
            assertEquals(77, (int) engine.vetoProbeAt(0, 0),
                    "原始特征快筛也要按主河槽选择，最近河岸不在河槽内不能提前判无水");
            current.set(null, withCeiling(previous, 1));
            assertEquals(Integer.MIN_VALUE, (int) engine.vetoProbeAt(0, 0));
            current.set(null, withCeiling(previous, 100));
            assertEquals(77, (int) engine.vetoProbeAt(0, 0));
        } finally {
            current.set(null, previous);
            engine.close();
        }
    }

    @Test void lowerRaiseAndRestoreCeilingRefreshesAllQueriesOnTheSameThread() throws Exception {
        Field current = currentConfig();
        StreamsPrewarmConfig previous = StreamsPrewarmConfig.current();
        RiverEngine engine = engine();
        try {
            current.set(null, withCeiling(previous, 1));
            assertFalse(engine.plan(0, 0).inCorridor());
            assertFalse(engine.planLean(0, 0).inCorridor());
            assertNull(engine.altPlan(0, 0));
            assertFalse(engine.inCorridor(0, 0), "洞穴不应为被高度门过滤的河道让路");
            assertEquals(Integer.MIN_VALUE, (int) engine.vetoProbeAt(0, 0));

            current.set(null, withCeiling(previous, 100));
            ColumnPlan actual = engine.plan(0, 0);
            assertTrue(actual.inChannel());
            assertTrue(engine.planLean(0, 0).inChannel());
            assertTrue(engine.inCorridor(0, 0));
            assertEquals(actual.waterSurfaceY(), (int) engine.vetoProbeAt(0, 0));
            assertNotNull(engine.altPlan(0, 0), "热改后应重新找到另一条河道");

            current.set(null, withCeiling(previous, 1));
            assertFalse(engine.plan(0, 0).inCorridor());
            assertFalse(engine.planLean(0, 0).inCorridor());
            assertNull(engine.altPlan(0, 0));
            assertFalse(engine.inCorridor(0, 0));
            assertEquals(Integer.MIN_VALUE, (int) engine.vetoProbeAt(0, 0));
        } finally {
            current.set(null, previous);
            engine.close();
        }
    }

    @Test void exactCeilingAndStreamsSwitchApplyToAlternativeAndPrimaryPlans() throws Exception {
        Field current = currentConfig();
        StreamsPrewarmConfig previous = StreamsPrewarmConfig.current();
        RiverEngine engine = engine();
        try {
            current.set(null, withCeiling(previous, 100));
            int water = engine.plan(0, 0).waterSurfaceY();
            current.set(null, withCeiling(previous, water));
            assertTrue(engine.plan(0, 0).inChannel(), "等于上限仍能施工");
            engine.setStreamsEnabled(false);
            assertFalse(engine.plan(0, 0).inCorridor());
            assertFalse(engine.planLean(0, 0).inCorridor());
            assertNull(engine.altPlan(0, 0));
            assertFalse(engine.inCorridor(0, 0));
            assertEquals(Integer.MIN_VALUE, (int) engine.vetoProbeAt(0, 0));
            engine.setStreamsEnabled(true);
            assertTrue(engine.plan(0, 0).inChannel());
        } finally {
            current.set(null, previous);
            engine.close();
        }
    }

    @Test void featureVetoUsesFinalLakeOutletHeightInsteadOfApproximateInset() throws Exception {
        Field current = currentConfig();
        StreamsPrewarmConfig previous = StreamsPrewarmConfig.current();
        RiverEngine engine = engine(List.of(new Lake(79, 3, 1, -3, 0, 1, 1, new long[]{1L})));
        try {
            current.set(null, withCeiling(previous, 100));
            assertEquals(79, engine.planLean(0, 0).waterSurfaceY());
            current.set(null, withCeiling(previous, 78));
            assertFalse(engine.planLean(0, 0).inCorridor());
            assertEquals(Integer.MIN_VALUE, (int) engine.vetoProbeAt(0, 0),
                    "原始内切水位77不能覆盖实际湖口水位79");
            current.set(null, withCeiling(previous, 79));
            assertEquals(79, (int) engine.vetoProbeAt(0, 0));
        } finally {
            current.set(null, previous);
            engine.close();
        }
    }

    @Test void realStructureFootprintEntryHonorsFilteredAndEnabledRivers() throws Exception {
        Field current = currentConfig();
        StreamsPrewarmConfig previous = StreamsPrewarmConfig.current();
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        var registries = net.minecraft.data.registries.VanillaRegistries.createLookup();
        var lookup = registries.asGetterLookup();
        var state = net.minecraft.world.level.levelgen.RandomState.create(
                lookup, net.minecraft.world.level.levelgen.NoiseGeneratorSettings.OVERWORLD, 41);
        Field routesField = StreamsWorldgen.class.getDeclaredField("WORLDGEN_ENGINES");
        routesField.setAccessible(true);
        Object routes = routesField.get(null);
        var attach = routes.getClass().getDeclaredMethod("attach",
                net.minecraft.world.level.levelgen.RandomState.class, RiverEngine.class);
        var detach = routes.getClass().getDeclaredMethod("detach",
                net.minecraft.world.level.levelgen.RandomState.class, RiverEngine.class);
        attach.setAccessible(true);
        detach.setAccessible(true);
        // 同轴的高窄河在最近距离上始终优先，实际低宽河仍覆盖两侧河槽。
        RiverEngine engine = engine(List.of(), List.of(
                new RiverSegment(-64, 0, 160, 1, 64, 0, 160, 1),
                new RiverSegment(-64, 0, 80, 6, 64, 0, 80, 6)));
        try {
            attach.invoke(routes, state, engine);
            var box = new BoundingBox(-3, 65, -3, 3, 90, 3);
            current.set(null, withCeiling(previous, 1));
            assertFalse(StreamsWorldgen.structureFootprintOnStream(state, box));
            current.set(null, withCeiling(previous, 100));
            assertTrue(StreamsWorldgen.structureFootprintOnStream(state, box));
            assertTrue(StreamsWorldgen.structureFootprintOnStream(state, box, true));
            var north = box.moved(0, 0, -36);
            var south = box.moved(0, 0, 36);
            var group = new BoundingBox(-3, 65, -39, 3, 90, 39);
            assertTrue(StreamsWorldgen.structureFootprintOnStream(state, group));
            var village = registries.lookupOrThrow(Registries.STRUCTURE).getOrThrow(BuiltinStructures.VILLAGE_PLAINS).value();
            var bank = new BuriedTreasurePiece(new BlockPos(0, 80, 29));
            var single = new StructureStart(village, new ChunkPos(0, 1), 0, new PiecesContainer(List.of(bank)));
            assertEquals(17, single.getBoundingBox().minZ(), "原版地形适配向外扩展 12 格");
            assertTrue(StreamsWorldgen.structureFootprintOnStream(state, single.getBoundingBox()));
            assertFalse(StreamsWorldgen.structureFootprintOnStream(state, bank.getBoundingBox()));
            var submerged = new BuriedTreasurePiece(new BlockPos(0, 80, 0));
            var wet = new StructureStart(village, new ChunkPos(0, 0), 0, new PiecesContainer(List.of(submerged)));
            var underground = new BuriedTreasurePiece(new BlockPos(0, 63, 0));
            var deep = new StructureStart(village, new ChunkPos(0, 0), 0, new PiecesContainer(List.of(underground)));
            for (boolean survey : new boolean[]{true, false}) {
                assertFalse(StreamsWorldgen.structureStartOnStream(state, single, survey), "单件结构只按实际占地留边");
                assertFalse(StreamsWorldgen.structureStartOnStream(state, deep, survey), "地下单件只按实际高度判断");
                assertTrue(StreamsWorldgen.structureStartOnStream(state, wet, survey), "占用河槽时仍需避让");
                assertFalse(StreamsWorldgen.structureFootprintOnStream(state, group, survey, List.of(north, south)),
                        "两岸房屋之间的空地允许过水");
                assertTrue(StreamsWorldgen.structureFootprintOnStream(state, group, survey, List.of(north, box, south)),
                        "河上有实际构件时仍需避让");
                assertFalse(StreamsWorldgen.structureFootprintOnStream(state, group, survey, List.of(north, box.moved(0, -36, 0))),
                        "远处楼房的高度不能套到河床下的构件上");
            }
            int ready = engine.cachedPlateCount();
            assertFalse(StreamsWorldgen.structureFootprintOnStream(state, box.moved(32000, 0, 0), true));
            assertEquals(ready, engine.cachedPlateCount());
            engine.setStreamsEnabled(false);
            assertFalse(StreamsWorldgen.structureFootprintOnStream(state, box));
        } finally {
            detach.invoke(routes, state, engine);
            current.set(null, previous);
            engine.close();
        }
    }

    @Test void lowConstructionCeilingKeepsLowLakesPreviewAndLaterRiverHeightChanges() throws Exception {
        Field current = currentConfig();
        StreamsPrewarmConfig previous = StreamsPrewarmConfig.current();
        RiverEngine engine = engine(List.of(new Lake(0, 3, 1, 0, 0, 1, 1, new long[]{1L})));
        try {
            current.set(null, withCeiling(previous, 1));
            assertEquals(63, engine.config().seaLevel());
            assertFalse(engine.plan(0, 0).inCorridor(), "高于上限的河道不参与施工");
            assertEquals(0, engine.lakeAt(0, 0).level(), "低于海平面的有效湖泊仍依赖基础河网");
            assertTrue(engine.inAnyChannel(0, 0), "原始流向查询仍可使用河槽");
            assertTrue(engine.corridorNearChunk(0, 0, 16));
            assertEquals(0, (int) (engine.vetoProbeAt(0, 0) >> 32));
            assertEquals(new RiverPreview.Column(true, -3, 0), engine.peekPreview(0, 0).column(0, 0));
            current.set(null, withCeiling(previous, 100));
            assertTrue(engine.plan(0, 0).inChannel(), "提高施工上限后仍须能使用原始河网");
            assertEquals(0, engine.lakeAt(0, 0).level());
        } finally {
            current.set(null, previous);
            engine.close();
        }
    }

    private static Field currentConfig() throws Exception {
        Field current = StreamsPrewarmConfig.class.getDeclaredField("current");
        current.setAccessible(true);
        return current;
    }

    private static StreamsPrewarmConfig withCeiling(StreamsPrewarmConfig value, int ceiling) {
        return new StreamsPrewarmConfig(value.enabled(), value.runtimeEnabled(),
                value.startupRadiusChunks(), value.runtimeRadiusChunks(), value.runtimeStrideChunks(),
                value.runtimeScanIntervalTicks(), value.startupSamplerThreads(), value.runtimeSamplerThreads(),
                value.startupPlateWorkers(), ceiling);
    }

    private static RiverEngine engine() {
        return engine(List.of());
    }

    private static RiverEngine engine(List<Lake> lakes) {
        return engine(lakes, List.of(
                new RiverSegment(-64, 0, 80, 3, 64, 0, 80, 3),
                new RiverSegment(-64, 1, 82, 3, 64, 1, 82, 3)));
    }

    private static RiverEngine overlappingEngine() {
        return engine(List.of(), List.of(
                new RiverSegment(-64, 2, 160, 1, 64, 2, 160, 1),
                new RiverSegment(-64, 5, 80, 6, 64, 5, 80, 6)));
    }

    private static RiverEngine engine(List<Lake> lakes, List<RiverSegment> segments) {
        StreamsConfig config = StreamsConfig.defaults();
        RiverEngine engine = new RiverEngine(41, config,
                (x, z) -> fail("冻结河道不应重新计算地形"));
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey key) {
                return NetworkTracer.assemble(key, segments, lakes, config);
            }
            @Override public void save(PlateKey key, RiverNetwork network) {
                fail("冻结河道不应重新保存");
            }
        });
        for (PlateKey key : engine.platesNear(8, 8, config.gridSpacing() + 64)) {
            engine.networkFor(key);
        }
        return engine;
    }
}
