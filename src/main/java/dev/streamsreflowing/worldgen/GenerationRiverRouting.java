package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.RiverEngine;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.RandomState;

/** 洞穴与结构回调没有世界句柄，用本次生成的随机状态精确匹配主世界河网。 */
final class GenerationRiverRouting {
    private final ConcurrentHashMap<RandomState, RiverEngine> engines = new ConcurrentHashMap<>();

    static boolean supports(ResourceKey<Level> dimension) {
        return Level.OVERWORLD.equals(dimension);
    }

    void attach(RandomState state, RiverEngine engine) {
        engines.put(state, engine);
    }

    RiverEngine find(RandomState state) {
        var engine = engines.get(state);
        return engine == null || engine.isClosed() ? null : engine;
    }

    long estimatedPlateBytes() {
        long bytes = 0;
        for (RiverEngine engine : engines.values()) bytes += engine.estimatedPlateBytes();
        return bytes;
    }

    void detach(RandomState state, RiverEngine engine) {
        // 晚到的卸载只移除自己的索引项，不能撤销新注册的引擎。
        engines.remove(state, engine);
    }

    void clear() {
        engines.clear();
    }
}
