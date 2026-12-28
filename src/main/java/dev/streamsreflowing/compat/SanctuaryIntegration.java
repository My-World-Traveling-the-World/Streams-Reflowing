package dev.streamsreflowing.compat;

import dev.streamsreflowing.Constants;
import dev.streamsreflowing.core.SanctuaryAreas;
import dev.streamsreflowing.worldgen.StreamsWorldgen;
import java.util.function.Function;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** 仅在主世界装配时取一次几何。兼容没有发布边界的旧包，群系标签仍参与施工检查。 */
public final class SanctuaryIntegration {
    private SanctuaryIntegration() {}

    public static void register() {
        // 已有引擎可能由其他模组在巨构 LOAD 之前创建。只更新它的可施工范围，不主动建板。
        var phase = ResourceLocation.fromNamespaceAndPath("streamsreflowing", "read_sanctuary_bounds");
        ServerWorldEvents.LOAD.addPhaseOrdering(Event.DEFAULT_PHASE, phase);
        ServerWorldEvents.LOAD.register(phase, (server, level) -> {
            if (level.dimension() != Level.OVERWORLD) return;
            var engine = StreamsWorldgen.engineIfPresent(level);
            if (engine != null) engine.setSanctuaries(read(level));
        });
    }

    public static SanctuaryAreas read(ServerLevel level) {
        return new SanctuaryAreas(circle(level, "plaincraft_erdtree_sanctuary"), circle(level, "ac_nailong_1"));
    }

    @SuppressWarnings("unchecked")
    private static SanctuaryAreas.Circle circle(ServerLevel level, String mod) {
        Object provider = FabricLoader.getInstance().getObjectShare().get(mod + ":bounds_v1");
        if (!(provider instanceof Function<?, ?>)) return null;
        try {
            int[] data = ((Function<ServerLevel, int[]>) provider).apply(level);
            if (data == null) return null;
            var circle = SanctuaryAreas.Circle.fromBounds(data);
            if (circle != null) return circle;
            Constants.LOG.warn("{} 提供的巨构边界无效，沿用群系标签", mod);
        } catch (RuntimeException ex) {
            Constants.LOG.warn("{} 巨构边界读取失败，沿用群系标签", mod, ex);
        }
        return null;
    }

}
