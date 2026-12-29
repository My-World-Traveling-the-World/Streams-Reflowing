package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.RiverEngine;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;

/** 群系回调没有世界参数，按主世界引擎发布一份完整快照，以群系实例识别读取方。 */
public final class StreamBiomeBridge {
    private record Binding(RiverEngine owner, LandProbe probe, Biome stream, MobSpawnSettings spawns) {}
    private static volatile Binding active;

    private StreamBiomeBridge() {
    }

    static synchronized void attach(RiverEngine engine, LandProbe probe) {
        active = new Binding(engine, probe, null, null);
    }

    static void set(RiverEngine engine, Biome biome, MobSpawnSettings spawns) {
        Binding binding = active;
        if (binding == null || binding.owner != engine || binding.stream == biome) return;
        synchronized (StreamBiomeBridge.class) {
            // 旧世界的清雪任务可能在新世界注册后才完成。
            if (active == binding && !engine.isClosed()) {
                active = new Binding(engine, binding.probe, biome, spawns);
            }
        }
    }

    public static LandProbe probeFor(Object biome) {
        Binding binding = active;
        return binding != null && binding.stream != null && binding.stream == biome ? binding.probe : null;
    }

    public static MobSpawnSettings spawnsFor(Object biome) {
        Binding binding = active;
        return binding != null && binding.stream == biome ? binding.spawns : null;
    }

    static synchronized void detach(RiverEngine engine) {
        if (active != null && active.owner == engine) active = null;
    }

    public static synchronized void clear() {
        active = null;
    }

    public static interface LandProbe {
        public Holder<Biome> at(int var1, int var2, int var3);
    }
}

