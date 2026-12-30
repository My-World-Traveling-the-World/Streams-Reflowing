package dev.streamsreflowing.compat.streamscontrol;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public record StreamsPrewarmConfig(
        boolean enabled,
        boolean runtimeEnabled,
        int startupRadiusChunks,
        int runtimeRadiusChunks,
        int runtimeStrideChunks,
        int runtimeScanIntervalTicks,
        int startupSamplerThreads,
        int runtimeSamplerThreads,
        int startupPlateWorkers,
        // 河流与湖泊的施工高度上限，由现有性能页保存到预热配置文件。
        // 查询时读取当前值，允许玩家保留低于海平面的上限。
        int maxRiverPlanY) {
    /**
     * Configuration safety bound, not a Streams/gameplay radius limit.
     * The prewarm implementation materializes every plate and Future up front,
     * so accepting arbitrary integers would turn a typo into an OOM.
     */
    // No longer the old 512-chunk gameplay limit. This is only an input guard;
    // the actual workload is bounded dynamically by MAX_PREWARM_PLATES below.
    public static final int MAX_PREWARM_RADIUS_CHUNKS = 8192;
    public static final IntRange SCAN_TICKS = new IntRange(20, 1200);
    public static final IntRange RIVER_PLAN_Y = new IntRange(-64, 3200);

    /** 配置读取、输入框长度与保存统一使用数值范围。负号也占一位。 */
    public record IntRange(int min, int max) {
        public int clamp(int value) {
            return Math.clamp(value, min, max);
        }

        public int inputLength() {
            return Math.max(Integer.toString(min).length(), Integer.toString(max).length());
        }

        public boolean accepts(String text) {
            // 允许输入中的空串和单个负号，提交时未完成的输入沿用上次值。
            int start = min < 0 && text.startsWith("-") ? 1 : 0;
            for (int i = start; i < text.length(); i++) {
                if (!Character.isDigit(text.charAt(i))) return false;
            }
            return true;
        }
    }

    public static final int MAX_PREWARM_PLATES = 300_000;
    private static final Logger LOGGER = LoggerFactory.getLogger("PlainCraft Streams Safety");
    public static final String FILE_NAME = "plaincraft-streams-prewarm.properties";
    public static final String DEFAULT_FILE = """
            # PlainCraft Streams Reflowing prewarm configuration.
            # Restart the game or server after changing this file.
            # Both switches default to on when missing. Write true to enable or false to disable.
            # Empty values, 0, 1 and other unrecognized values disable the corresponding switch.
            enabled=true

            # Exact river plans are built for this radius around world spawn before entry.
            # This does not generate Minecraft chunks. 0 disables startup prewarm.
            # The old 512-chunk UI cap is removed; an internal plate-count guard prevents OOM.
            startupRadiusChunks=128

            # During play, one low-priority owner gradually keeps this radius ready around players.
            # 0 disables runtime prewarm.
            runtimeRadiusChunks=128

            # Master switch for the in-play background river planning (runtime prewarm).
            # This does NOT affect startup prewarm. Set false to stop all in-play planning.
            runtimeEnabled=true

            # Re-scan after a player moves this many chunks from the last scheduled center.
            # 0.1.68：32 -> 128（与 RoadWeaver 的 followStep 同口径）。32 区块 = 512 方块太短，
            # 游玩中几乎一直在重扫；且本值同时是「移动触发距离」，放大后移动不再频繁触发。
            runtimeStrideChunks=128

            # Runtime re-scan interval. 1200 ticks = 60 seconds.
            # 0.1.68：100(5 秒) -> 1200(60 秒)，与 RoadWeaver 的动态规划检查同口径。
            # 真机取证：5 秒一次的扫描叠加 CPU 侧地形采样，是「一移动就掉帧」与
            # 「突然高占用」（Streams 分族峰值 10.73 核）的主因。
            runtimeScanIntervalTicks=1200

            # 0 selects a CPU/heap-adaptive startup value and keeps coordination capacity free.
            startupSamplerThreads=0

            # Terrain sampler workers used after world entry.
            runtimeSamplerThreads=2

            # 0 automatically scales concurrent plate owners with the sampler pool.
            startupPlateWorkers=0

            # River height gate: a river plan whose water surface or bed sits above this Y
            # is reported as absent, so the worldgen and RoadWeaver see plain terrain with
            # no riverbed to avoid or bridge. 140 is the long-standing value and is the
            # default; raise it only together with the world-height ceiling.
            maxRiverPlanY=140
            """;
    private static volatile StreamsPrewarmConfig current = defaults();

    public static StreamsPrewarmConfig current() {
        return current;
    }

    public static synchronized StreamsPrewarmConfig reload() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
        try {
            Files.createDirectories(path.getParent());
            if (Files.notExists(path)) {
                Files.writeString(path, DEFAULT_FILE, StandardCharsets.UTF_8);
            }
            Properties properties = new Properties();
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            current = from(properties);
            LOGGER.info("Streams prewarm config: enabled={}, sampler=CPU, runtimeEnabled={}, "
                            + "startupRadius={} chunks, runtimeRadius={} chunks, runtimeStride={} chunks, "
                            + "scanInterval={} ticks, startupSamplers={}, runtimeSamplers={}, plateWorkers={}, "
                            + "maxRiverPlanY={}, processors={}, maxHeapMiB={}.",
                    current.enabled(), current.runtimeEnabled(),
                    current.startupRadiusChunks(), current.runtimeRadiusChunks(),
                    current.runtimeStrideChunks(), current.runtimeScanIntervalTicks(),
                    current.startupSamplerThreads(),
                    current.runtimeSamplerThreads(), current.startupPlateWorkers(),
                    current.maxRiverPlanY(),
                    Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory() / (1024L * 1024L));
        } catch (IOException | RuntimeException failure) {
            current = defaults();
            LOGGER.warn("Could not load {}; using defaults", path, failure);
        }
        return current;
    }

    static StreamsPrewarmConfig from(Properties properties) {
        int processors = Math.max(1, Runtime.getRuntime().availableProcessors());
        int configuredStartupThreads = integer(properties, "startupSamplerThreads", 0, 0, processors);
        int configuredPlateWorkers = integer(properties, "startupPlateWorkers", 0, 0,
                Math.min(12, processors));
        StreamsStartupHardwareProfile startupProfile = StreamsStartupHardwareProfile.current(
                configuredStartupThreads, configuredPlateWorkers);
        int runtimeRadius = integer(properties, "runtimeRadiusChunks", 128, 0,
                MAX_PREWARM_RADIUS_CHUNKS);
        // 0.1.68：默认 32 -> 128，上限仍是 MAX_PREWARM_RADIUS_CHUNKS。
        int runtimeStride = integer(properties, "runtimeStrideChunks", 128, 1,
                MAX_PREWARM_RADIUS_CHUNKS);
        if (runtimeRadius > 0) runtimeStride = Math.min(runtimeStride, runtimeRadius);
        return new StreamsPrewarmConfig(
                parseSwitch(properties.getProperty("enabled")),
                parseSwitch(properties.getProperty("runtimeEnabled")),
                integer(properties, "startupRadiusChunks", 128, 0,
                        MAX_PREWARM_RADIUS_CHUNKS),
                runtimeRadius,
                runtimeStride,
                // 0.1.68：默认 100(5 秒) -> 1200(60 秒)；上限本就是 1200，无需改动。
                integer(properties, "runtimeScanIntervalTicks", 1200, SCAN_TICKS.min(), SCAN_TICKS.max()),
                startupProfile.samplerThreads(),
                integer(properties, "runtimeSamplerThreads", 2, 1, Math.min(8, processors)),
                startupProfile.plateWorkers(),
                integer(properties, "maxRiverPlanY", 140, RIVER_PLAN_Y.min(), RIVER_PLAN_Y.max()));
    }

    private static StreamsPrewarmConfig defaults() {
        int processors = Math.max(1, Runtime.getRuntime().availableProcessors());
        StreamsStartupHardwareProfile startupProfile = StreamsStartupHardwareProfile.current(0, 0);
        // 0.1.68：runtimeStride 32 -> 128，runtimeScanIntervalTicks 100 -> 1200（与 DEFAULT_FILE 一致）。
        return new StreamsPrewarmConfig(true, true, 128, 128, 128, 1200,
                startupProfile.samplerThreads(), 2, startupProfile.plateWorkers(), 140);
    }

    /** Both prewarm switches default to on. Historically only an explicit true enables a present key. */
    public static boolean parseSwitch(String raw) {
        return raw == null || Boolean.parseBoolean(raw.trim());
    }

    private static int integer(Properties properties, String key, int fallback, int min, int max) {
        String raw = properties.getProperty(key);
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(raw.trim())));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
