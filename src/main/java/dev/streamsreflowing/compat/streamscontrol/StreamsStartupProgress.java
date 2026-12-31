package dev.streamsreflowing.compat.streamscontrol;

import dev.streamsreflowing.core.plate.PlateKey;
import java.util.LinkedHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public final class StreamsStartupProgress {
    /** 进度属于发起它的会话；旧任务晚到只能处理旧数据。 */
    private static Object owner;
    // 展示阶段不参与存档，也不改变预热就绪契约。
    public enum Stage { INITIALIZING, CACHE_CHECK, BUILDING, FINISHED, FAILED }
    private static Stage stage = Stage.FINISHED;
    private static Stage failureStage = Stage.FINISHED;
    private static long endedAtNanos;
    private static StreamsPrewarmConfig startupConfig;
    private static long cacheStartedNanos;
    private static long buildStartedNanos;
    private static int checked;
    private static int failedPlates;
    private static int restoredPlates;
    private static int builtPlates;
    // 只有已开始执行的缺板任务进入此表，插入顺序即开始顺序，完成时立即摘除。
    private static final LinkedHashMap<PlateKey, Long> BUILDING = new LinkedHashMap<>();
    private static final AtomicBoolean ACTIVE = new AtomicBoolean();
    private static final AtomicInteger TOTAL_PLATES = new AtomicInteger();
    private static final AtomicInteger COMPLETED_PLATES = new AtomicInteger();
    private static final AtomicInteger ALREADY_READY_PLATES = new AtomicInteger();
    private static final AtomicInteger BUILD_WORKERS = new AtomicInteger();
    private static final AtomicInteger ACTIVE_WORKERS = new AtomicInteger();
    private static final AtomicLong STARTED_AT_NANOS = new AtomicLong();

    private StreamsStartupProgress() {
    }

    /** 先登记会话，再进入可能失败的配置加载、采样池和引擎初始化。 */
    static synchronized long initialize(Object session) {
        clear();
        owner = session;
        stage = Stage.INITIALIZING;
        long started = System.nanoTime();
        STARTED_AT_NANOS.set(started);
        ACTIVE.set(true);
        return started;
    }

    /** 使用本轮实际调度的配置。加载配置前和中途失败时允许缺少这些参数。 */
    static synchronized void configure(Object session, StreamsPrewarmConfig config) {
        if (owner == session && stage == Stage.INITIALIZING) startupConfig = config;
    }

    public static synchronized void begin(int totalPlates, int alreadyReadyPlates, int buildWorkers) {
        var session = new Object();
        initialize(session);
        begin(session, totalPlates, alreadyReadyPlates, buildWorkers);
    }

    static synchronized void begin(Object session, int totalPlates, int alreadyReadyPlates, int buildWorkers) {
        if (owner != session) return;
        stage = Stage.BUILDING;
        buildStartedNanos = System.nanoTime();
        endedAtNanos = 0L;
        failureStage = Stage.FINISHED;
        failedPlates = 0;
        builtPlates = 0;
        BUILDING.clear();
        TOTAL_PLATES.set(Math.max(0, totalPlates));
        COMPLETED_PLATES.set(Math.max(0, Math.min(totalPlates, alreadyReadyPlates)));
        ALREADY_READY_PLATES.set(Math.max(0, Math.min(totalPlates, alreadyReadyPlates)));
        BUILD_WORKERS.set(Math.max(1, buildWorkers));
        ACTIVE.set(totalPlates > 0);
    }

    static synchronized void beginCache(Object session, int total, int workers) {
        if (owner != session) return;
        begin(session, total, 0, workers);
        checked = 0;
        stage = Stage.CACHE_CHECK;
        cacheStartedNanos = buildStartedNanos;
        buildStartedNanos = 0L;
        ACTIVE.set(true);
    }

    static synchronized void cacheChecked(Object session, boolean ready, int restored) {
        if (owner != session || stage != Stage.CACHE_CHECK || checked >= TOTAL_PLATES.get()) return;
        checked++;
        if (ready) {
            ALREADY_READY_PLATES.incrementAndGet();
            COMPLETED_PLATES.incrementAndGet();
            restoredPlates = restored;
        }
    }

    static synchronized void buildStarted(Object session, PlateKey plate) {
        if (owner == session && stage == Stage.BUILDING) BUILDING.put(plate, System.nanoTime());
    }

    static synchronized void buildFinished(Object session, PlateKey plate, int completed, int restored, int built) {
        if (owner != session || stage != Stage.BUILDING || BUILDING.remove(plate) == null) return;
        if (completed < 0) {
            failedPlates++;
            return;
        }
        setCompleted(completed);
        restoredPlates = restored;
        builtPlates = built;
    }

    static synchronized void fail(Object session) {
        if (owner != session || stage == Stage.FAILED || stage == Stage.FINISHED) return;
        failureStage = stage;
        endedAtNanos = System.nanoTime();
        stage = Stage.FAILED;
        BUILDING.clear();
        ACTIVE_WORKERS.set(0);
        ACTIVE.set(false);
    }

    static synchronized void workerStarted(Object session) {
        if (owner == session && ACTIVE.get()) ACTIVE_WORKERS.incrementAndGet();
    }

    static synchronized void workerFinished(Object session) {
        if (owner == session) ACTIVE_WORKERS.updateAndGet(count -> Math.max(0, count - 1));
    }

    public static synchronized void setCompleted(int completedPlates) {
        COMPLETED_PLATES.set(Math.max(0, Math.min(TOTAL_PLATES.get(), completedPlates)));
    }

    public static synchronized void finish() {
        if (stage == Stage.FAILED || stage == Stage.FINISHED) return;
        endedAtNanos = System.nanoTime();
        stage = Stage.FINISHED;
        BUILDING.clear();
        ACTIVE_WORKERS.set(0);
        COMPLETED_PLATES.set(TOTAL_PLATES.get());
        ACTIVE.set(false);
    }

    static synchronized void finish(Object session) {
        if (owner == session) finish();
    }

    static synchronized void clear(Object session) {
        if (owner == session) clear();
    }

    public static synchronized void clear() {
        owner = null;
        startupConfig = null;
        cacheStartedNanos = 0L;
        buildStartedNanos = 0L;
        stage = Stage.FINISHED;
        failureStage = Stage.FINISHED;
        endedAtNanos = 0L;
        checked = 0;
        failedPlates = 0;
        restoredPlates = 0;
        builtPlates = 0;
        BUILDING.clear();
        ACTIVE.set(false);
        TOTAL_PLATES.set(0);
        COMPLETED_PLATES.set(0);
        ALREADY_READY_PLATES.set(0);
        BUILD_WORKERS.set(0);
        ACTIVE_WORKERS.set(0);
        STARTED_AT_NANOS.set(0L);
    }

    public static boolean isActive() {
        return ACTIVE.get();
    }

    /** 未知板块总量和初始化失败也需要显示真实状态。 */
    public static synchronized boolean isVisible() {
        return ACTIVE.get() || stage == Stage.FAILED;
    }

    public static synchronized Snapshot snapshot() {
        int total = TOTAL_PLATES.get();
        int completed = Math.min(total, COMPLETED_PLATES.get());
        long startedAt = STARTED_AT_NANOS.get();
        long now = endedAtNanos == 0L ? System.nanoTime() : endedAtNanos;
        long elapsedMillis = startedAt == 0L
                ? 0L
                : TimeUnit.NANOSECONDS.toMillis(Math.max(0L, now - startedAt));
        var slowest = BUILDING.firstEntry();
        long buildingMillis = slowest == null ? 0L
                : TimeUnit.NANOSECONDS.toMillis(Math.max(0L, now - slowest.getValue()));
        long buildStart = buildStartedNanos == 0L ? now : buildStartedNanos;
        // 初始化中断或直接开建时没有缓存阶段。清空会话后所有用时均归零。
        long cacheStart = cacheStartedNanos == 0L ? buildStart : cacheStartedNanos;
        long initMillis = startedAt == 0L ? 0L : TimeUnit.NANOSECONDS.toMillis(cacheStart - startedAt);
        return new Snapshot(ACTIVE.get(), total, completed, ALREADY_READY_PLATES.get(),
                BUILD_WORKERS.get(), elapsedMillis, stage, checked, failedPlates, failureStage, ACTIVE_WORKERS.get(),
                restoredPlates, builtPlates, slowest == null ? null : slowest.getKey(), buildingMillis,
                startupConfig, initMillis,
                TimeUnit.NANOSECONDS.toMillis(buildStart - cacheStart));
    }

    public record Snapshot(boolean active, int totalPlates, int completedPlates,
                           int alreadyReadyPlates, int buildWorkers, long elapsedMillis,
                           Stage stage, int checkedPlates, int failedPlates, Stage failureStage, int activeWorkers,
                           int restoredPlates, int builtPlates, PlateKey slowestPlate, long slowestMillis,
                           StreamsPrewarmConfig config, long initMillis, long cacheMillis) {
        /** 快速复用时避免进度卡一闪而过，真正的建板和异常立即展示。 */
        public boolean showCard() {
            return stage == Stage.FAILED || active && (stage == Stage.BUILDING || elapsedMillis >= 750);
        }

        public int sharedPlates() {
            return Math.max(0, completedPlates - restoredPlates - builtPlates);
        }

        /** 仅表示就绪比例，探测过的缺板、失败和仍在排队的工作都不能点亮河段。 */
        public int percent() {
            if (totalPlates <= 0) return 0;
            return (int) (100L * completedPlates / totalPlates);
        }
    }
}
