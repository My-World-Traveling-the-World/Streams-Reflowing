package dev.streamsreflowing.compat;

import dev.streamsreflowing.api.RiverPlanApi;
import dev.streamsreflowing.compat.streamscontrol.StreamsPrewarmService;
import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.compose.ColumnPlan;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.plate.PlateSource;
import dev.streamsreflowing.worldgen.FileNetworkStore;
import dev.streamsreflowing.worldgen.StreamsWorldgen;
import java.util.Arrays;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.WorldGenLevel;

/** 只有提供方理解游戏世界和内部计划；对外不泄露ColumnPlan/Lake/PlateKey。 */
public final class StreamsPlanProvider implements RiverPlanApi.Provider {
    @Override public RiverPlanApi.Session open(Object world) {
        if (!(world instanceof WorldGenLevel level)) throw new IllegalArgumentException("需要服务端世界句柄");
        ServerLevel serverLevel = level.getLevel();
        var active = StreamsPrewarmService.planSessionActive(serverLevel);
        RiverEngine engine = StreamsWorldgen.engineForPlan(level, active);
        return new WorldBoundRiverSession(new EngineSession(engine, serverLevel),
                () -> active.getAsBoolean() && !engine.isClosed()
                        && StreamsWorldgen.engineIfPresent(serverLevel) == engine);
    }

    @Override public RiverPlanApi.Startup startup(Object world) {
        if (!(world instanceof WorldGenLevel level)) throw new IllegalArgumentException("需要服务端世界句柄");
        // 非主世界没有预热任务，让等待方看到明确终态。
        if (!StreamsWorldgen.supports(level)) return new RiverPlanApi.Startup(0, RiverPlanApi.Phase.DISABLED, "河流只支持主世界");
        return StreamsPrewarmService.startupStatus(level.getLevel());
    }

    record EngineSession(RiverEngine engine, ServerLevel level) implements RiverPlanApi.Session {
        private static final RiverPlanApi.Column EMPTY_COLUMN = columnOf(ColumnPlan.NONE);
        private static final RiverPlanApi.Lake EMPTY_LAKE =
                new RiverPlanApi.Lake(false, Integer.MIN_VALUE, Integer.MIN_VALUE);

        @Override public Object identity() { return engine; }
        @Override public RiverPlanApi.MacroWaterScope macroWaterScope() {
            int radius = StreamsPrewarmService.completedRadiusBlocks(level);
            if (radius == 0) return RiverPlanApi.MacroWaterScope.NONE;
            // 水文算法改动也要使长城旧的粗采缓存失效；线程数与容量不影响地图。
            String rules = engine.config() + ":hydrologyRev=" + FileNetworkStore.HYDROLOGY_REVISION
                    + ":streams=" + dev.streamsreflowing.platform.Services.PLATFORM.generateStreams()
                    + ":maxY=" + dev.streamsreflowing.compat.streamscontrol.StreamsPrewarmConfig.current().maxRiverPlanY();
            return new RiverPlanApi.MacroWaterScope(radius, rules);
        }
        @Override public RiverPlanApi.Column column(int x, int z) {
            // 道路与长城只取断面。横向流速修正的两次额外采样留给实际施工。
            var plan = engine.planLean(x, z);
            return plan == ColumnPlan.NONE ? EMPTY_COLUMN : columnOf(plan);
        }
        private static RiverPlanApi.Column columnOf(ColumnPlan plan) {
            return new RiverPlanApi.Column(plan.inChannel(), plan.inCorridor(), plan.waterSurfaceY(),
                    plan.bedY(), plan.distance(), plan.width());
        }
        @Override public RiverPlanApi.Lake lake(int x, int z) {
            var lake = engine.lakeAt(x, z);
            return lake == null ? EMPTY_LAKE
                    : new RiverPlanApi.Lake(true, lake.level(), lake.level() - Math.max(1, lake.digDepth()));
        }
        @Override public List<RiverPlanApi.Plate> platesNear(double x, double z, double radius) {
            return Arrays.stream(engine.platesNear(x, z, radius))
                    .map(key -> new RiverPlanApi.Plate(key.cx(), key.cz())).toList();
        }
        @Override public void prewarm(RiverPlanApi.Plate plate) {
            engine.preparePlate(new PlateKey(plate.x(), plate.z()), PlateSource.PLAN_API);
        }
        @Override public RiverPlanApi.Startup startup() { return StreamsPrewarmService.startupStatus(level); }
    }
}
