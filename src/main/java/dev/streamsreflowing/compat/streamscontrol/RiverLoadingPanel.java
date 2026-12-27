package dev.streamsreflowing.compat.streamscontrol;

import java.util.Locale;
import net.minecraft.network.chat.Component;
import dev.streamsreflowing.compat.streamscontrol.StreamsStartupProgress.Snapshot;
import dev.streamsreflowing.compat.streamscontrol.StreamsStartupProgress.Stage;

/** 只读取一次预热快照。阶段切换时同时替换标题、计数和详情，避免把上一阶段的分母带到下一阶段。 */
public record RiverLoadingPanel(Component heading, Component primary, Component secondary,
        Row first, Row second, Component operation) {
    private static final String PREFIX = "plaincraft.streams.loading_progress.panel.";

    public record Row(Component label, Component value) {}

    public static Component text(String key, Object... args) {
        return Component.translatable(PREFIX + key, args);
    }

    private static Row row(String label, String value, Object... args) {
        return new Row(text(label), text(value, args));
    }

    private static String number(long value) {
        return value < 1000 ? Long.toString(value) : String.format(Locale.ROOT, "%,d", value);
    }

    /** 只有已知总量时才显示分数，绿色只用于已经处理的部分。 */
    private static Component count(String key, long done, long total) {
        if (total <= 0) return text(key, number(done));
        return text(key, Component.literal(number(done)).withStyle(style -> style.withColor(0x7FD07F))
                .append(Component.literal(" / " + number(total)).withStyle(style -> style.withColor(0xF0E6CC))));
    }

    public static String clock(long millis) {
        long seconds = Math.max(0L, millis) / 1000;
        return (seconds < 600 ? "0" : "") + seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    public static Component summary(Snapshot s) {
        if (s.stage() == Stage.FAILED) return text("stopped");
        return s.totalPlates() > 0 ? text("percent", s.percent()) : text("starting");
    }

    public static RiverLoadingPanel from(Snapshot s) {
        int total = s.totalPlates();
        int ready = s.completedPlates();
        return switch (s.stage()) {
            case INITIALIZING -> new RiverLoadingPanel(text("init"),
                    s.config() == null ? text("counting") : text("radius", number(s.config().startupRadiusChunks())),
                    Component.empty(), row("scope", "spawn"), row("cache", "preparing"), text("initOp"));
            case CACHE_CHECK -> new RiverLoadingPanel(text("check"), count("checked", s.checkedPlates(), total),
                    text("remaining", number(total - s.checkedPlates())),
                    row("cache", "hits", s.restoredPlates(), s.sharedPlates()),
                    row("results", "cacheResult", ready, s.checkedPlates() - ready), text("checkOp"));
            case BUILDING -> new RiverLoadingPanel(text("build"), count("ready", ready, total),
                    text("remaining", number(total - ready)), sources(s), longest(s),
                    s.failedPlates() > 0 ? text("failedOp", s.failedPlates())
                            : text(ready == total ? "finishing" : "buildOp"));
            case FINISHED -> new RiverLoadingPanel(text("done"), count("ready", ready, total),
                    text("failed", s.failedPlates()), sources(s),
                    row("timing", "breakdown", clock(s.initMillis()), s.cacheMillis(),
                            clock(s.elapsedMillis() - s.initMillis() - s.cacheMillis())), text("handoff"));
            case FAILED -> failure(s);
        };
    }

    private static Row sources(Snapshot s) {
        return row("sources", "bySource", s.builtPlates(), s.restoredPlates(), s.sharedPlates());
    }

    private static Row longest(Snapshot s) {
        var plate = s.slowestPlate();
        if (plate == null) return row("workers", "running", s.activeWorkers(), s.buildWorkers());
        return row("longest", "plate", plate.cx(), plate.cz(), clock(s.slowestMillis()));
    }

    private static RiverLoadingPanel failure(Snapshot s) {
        if (s.failureStage() == Stage.INITIALIZING) {
            return new RiverLoadingPanel(text("initFail"), text("unknownTotal"), Component.empty(),
                    row("location", "init"), row("build", "notStarted"), text("seeLog"));
        }
        boolean checking = s.failureStage() == Stage.CACHE_CHECK;
        return new RiverLoadingPanel(text(checking ? "checkFail" : "buildFail"),
                count("ready", s.completedPlates(), s.totalPlates()),
                checking ? count("checked", s.checkedPlates(), s.totalPlates()) : text("failed", s.failedPlates()),
                sources(s), row("missing", "missingDetail", s.totalPlates() - s.completedPlates()), text("seeLog"));
    }

    public static Row sampling(Snapshot s) {
        var config = s.config();
        if (config == null) return row("sampling", "reading");
        return row("sampling", config.gpuTerrainSampling() ? "auto" : "cpu", number(config.startupRadiusChunks()));
    }

    public static Row workers(Snapshot s) {
        if (s.config() == null) return row("workers", "reading");
        int samplers = s.config().startupSamplerThreads();
        if (s.stage() == Stage.BUILDING) return row("workers", "active", s.activeWorkers(), s.buildWorkers(), samplers);
        return row("workers", "limits", s.config().startupPlateWorkers(), samplers);
    }
}
