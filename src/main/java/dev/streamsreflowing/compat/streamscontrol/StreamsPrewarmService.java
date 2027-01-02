package dev.streamsreflowing.compat.streamscontrol;

import com.google.common.collect.MapMaker;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import dev.streamsreflowing.api.RiverPlanApi;
import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.plate.PlateSource;
import dev.streamsreflowing.worldgen.StreamsWorldgen;
import net.minecraft.core.BlockPos;
import net.shiroha233.roadweaver.api.outgoing.RiverReadinessBroadcast;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class StreamsPrewarmService {
    private static final Logger LOGGER = LoggerFactory.getLogger("PlainCraft Streams Safety");
    private static final double CHUNK_DEFER_MARGIN_BLOCKS = 48.0D;
    private static final int RUNTIME_QUEUE_CAPACITY = 256;
    /**
     * 0.1.73：运行时扫描的相位偏移（tick）。
     *
     * <p>RoadWeaver 的后台规划也从服务端启动起按 1200 tick 周期触发
     * （ServerPlanningHooks 的 {@code tick++ % 1200 == 0}，首次在 tick=0）。
     * 本服务的 {@code SERVER_TICKS.incrementAndGet() % 1200} 首次在 tick=1200，
     * 与 RoadWeaver 自第二个周期起完全同帧 —— 两者在同 tick 叠加玩家回填 +
     * 覆盖推进 + 河流 plate 枚举，是游玩掉帧的一个来源。加 600 tick 偏移
     * 把本服务的扫描错开到半周期（600/1800/3000...），与 RoadWeaver 的
     * 0/1200/2400... 完全错开，消除同帧双重扫描。</p>
     */
    private static final long SCAN_PHASE_OFFSET = 600L;
    /** 每秒刷新一次容量。与扫描同刻时共用一次负载建议，独占模式仍逐刻检查。 */
    private static final long CAPACITY_REFRESH_TICKS = 20L;
    /**
     * Runtime 预暖的单次扫描最多入队 plate 数与软队列深度上限。历史事故:
     * 玩家移动触发一次 scan 就把 57 个 plate 全塞进队列,而 owner 被压力
     * 限流压到 1,脏 chunk 越积越多,撞上 autosave 单次写盘 132~251 秒。
     * 这里把每轮入队量与在途量都封顶,让消化进度追上产生速度,避免保存时
     * 一次性背几十个 plate 的脏数据。
     */
    private static final int MAX_RUNTIME_PLATES_PER_SCAN = 8;
    private static final int MAX_RUNTIME_QUEUE_DEPTH = 16;
    /**
     * 0.1.69：运行期容量变更的迟滞窗口（纳秒）。
     *
     * <p>消除真机实测的 5⇄3 每秒振荡（15:59 一分钟 40 次、全程 84 次）。
     * 上升要求目标值连续保持 2 秒才采纳，下降只要求 1 秒 —— 下降更快是为了
     * 在真正出现压力时能及时让出资源，同时仍足以滤掉负载的瞬时抖动。</p>
     */
    private static final long RUNTIME_CAPACITY_RISE_HOLD_NANOS = 2_000_000_000L;
    private static final long RUNTIME_CAPACITY_FALL_HOLD_NANOS = 1_000_000_000L;
    /** 最近一次观察到的目标容量，以及它开始保持的时刻（迟滞用）。 */
    private static volatile int lastRuntimeCapacityTarget = -1;
    private static volatile long lastRuntimeCapacityTargetSinceNanos = 0L;
    private static final AtomicInteger THREAD_ID = new AtomicInteger();
    private static final AtomicLong SERVER_TICKS = new AtomicLong();
    /** 保存窗口深度计数:>0 表示服务端正在写盘(含嵌套调用)。 */
    private static final AtomicInteger SAVING_DEPTH = new AtomicInteger();
    private static final Object SAVING_GATE = new Object();
    private static long savingGeneration;
    // 只要旧世界句柄仍在，查询就应看到原会话的 STOPPED。状态不能反向持有世界。
    private static final ConcurrentMap<ServerLevel, WorldState> STATES = new MapMaker().weakKeys().makeMap();
    private static final StartupExecutorPool STARTUP_EXECUTOR = new StartupExecutorPool();
    private static final ThreadPoolExecutor RUNTIME_EXECUTOR = new ThreadPoolExecutor(
            1, StreamsRuntimeLoadPolicy.hardMaximumThreads(), 30L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(RUNTIME_QUEUE_CAPACITY),
            new NamedThreadFactory("Streams-Runtime-Prewarm-", Thread.MIN_PRIORITY),
            new ThreadPoolExecutor.AbortPolicy());

    static {
        RUNTIME_EXECUTOR.allowCoreThreadTimeOut(true);
    }

    private StreamsPrewarmService() {
    }

    public static void beginStartup(ServerLevel level) {
        if (level == null) return;
        BlockPos spawn = level.getSharedSpawnPos();
        beginStartup(level, spawn.getX(), spawn.getZ());
    }

    public static void beginStartup(ServerLevel level, int centerX, int centerZ) {
        if (!isOverworld(level)) return;
        WorldState state = STATES.computeIfAbsent(level, ignored -> new WorldState());
        if (!state.startup.begin()) return;
        try {
            long started = state.startupWork.initialize();
            StreamsPrewarmConfig config = StreamsPrewarmConfig.reload();
            if (!config.enabled() || config.startupRadiusChunks() <= 0) {
                state.startup.disabled();
                state.startupWork.close();
                return;
            }
            // 对外只交付本轮真实请求的半径，不能把加载后修改的 UI 数值冒充已预热范围。
            state.macroRadiusBlocks = config.startupRadiusChunks() * 16;
            StreamsStartupProgress.configure(state.startupWork, config);
            state.startupWork.enter();
            EngineContext context = context(level);
            if (context == null) {
                // 启用预热却没有引擎是失败，不能当成没有前置工作。
                throw new IllegalStateException("Streams startup engine unavailable");
            }
            List<PlateRef> plates = enumeratePlates(context, centerX, centerZ,
                    config.startupRadiusChunks());
            // 列表按距出生点所在格的距离排序，首板及其八邻板覆盖中心附近的跨板取样。
            context.engine().setStartupStructureChecks(true, plates.getFirst().key());
            StreamsSamplerModeController.ensureInitialPlateCacheCapacity(plates.size());
            int workers = config.startupPlateWorkers();
            ExecutorService executor = STARTUP_EXECUTOR.get(workers);
            // 第一段：并行探测磁盘缓存。上一局预热完成时每块板都已增量落盘
            // （saves/<world>/streamsreflowing/<dim>/r.<cx>.<cz>.srn），这里把它们读回内存，
            // 既计入 alreadyReady，也不再进入第二段的 build —— 第二次进同一存档就是 0 次构建。
            // 记录读盘进度；快速读回时无需切换到建板界面。
            long cacheStarted = System.nanoTime();
            state.startupWork.beginCache(plates.size(), workers);
            int[] states = primePlateStates(context, plates, executor, workers, state.startupWork);
            int ready = 0;
            int restoredFromDisk = 0;
            List<PlateRef> missing = new ArrayList<>();
            for (int index = 0; index < plates.size(); index++) {
                if (states[index] > 0) {
                    ready++;
                    if (states[index] == 2) restoredFromDisk++;
                } else {
                    missing.add(plates.get(index));
                }
            }
            final int alreadyReady = ready;
            final int restored = restoredFromDisk;
            boolean reuseAll = missing.isEmpty();
            if (!reuseAll) {
                LOGGER.info("Streams startup prewarm scheduled: center=({},{}), radius={} chunks, "
                                + "plates={}, alreadyReady={}, restoredFromDisk={}, buildOwners={}, "
                                + "samplerThreads={}, plateScale={}.",
                        centerX, centerZ, config.startupRadiusChunks(), plates.size(), alreadyReady,
                        restored, workers, config.startupSamplerThreads(), context.plateScale());
                state.startupWork.progress(plates.size(), alreadyReady, workers);
            }
            long buildStarted = System.nanoTime();
            int progressStep = Math.max(1, plates.size() / 10);
            CompletableFuture<Void> combined = reuseAll ? CompletableFuture.completedFuture(null)
                    : state.startupWork.submitPlates(executor, missing.size(), workers, slot -> {
                PlateRef plate = missing.get(slot);
                int done = state.startupWork.buildPlate(plate.key(),
                        () -> context.engine().preparePlate(plate.key(), PlateSource.STARTUP));
                if (done >= 0 && (done == plates.size() || done % progressStep == 0)) {
                    LOGGER.info("Streams startup prewarm progress: {}/{} plates, elapsedMs={}.",
                            done, plates.size(), elapsedMillis(started));
                }
            });
            state.startup.completeWhen(combined.whenComplete((ignored, failure) -> {
                state.startupWork.finish(failure == null);
                long elapsed = elapsedMillis(started);
                long initialization = (cacheStarted - started) / 1_000_000L;
                long beforeBuild = reuseAll ? elapsed : (buildStarted - started) / 1_000_000L;
                LOGGER.info("[SR-STARTUP-PHASES] initMs={} cacheMs={} buildMs={} totalMs={} success={} reuse={}",
                        initialization, beforeBuild - initialization, elapsed - beforeBuild, elapsed,
                        failure == null, reuseAll ? "ALL" : alreadyReady == 0 ? "NONE" : "PARTIAL");
                if (failure == null) {
                    int totalRestored = state.startupWork.restored();
                    int built = state.startupWork.built();
                    LOGGER.info("Streams startup prewarm complete: radius={} chunks, plates={}, "
                                    + "alreadyReady={}, restoredFromDisk={}, built={}, shared={}, elapsedMs={}.",
                            config.startupRadiusChunks(), plates.size(), alreadyReady, totalRestored,
                            built, plates.size() - totalRestored - built, elapsed);
                } else {
                    LOGGER.warn("Streams startup prewarm finished with an error after {} ms",
                            elapsed, unwrap(failure));
                }
            }));
        } catch (Throwable failure) {
            // 同步初始化与异步构建失败都必须留下结果，防止下游误报 ready。
            state.startup.failed(unwrap(failure));
            state.startupWork.failAndClose();
            LOGGER.warn("Could not start Streams startup prewarm", unwrap(failure));
        }
    }

    public static void awaitStartup(ServerLevel level) {
        WorldState state = STATES.get(level);
        if (state != null) state.startup.await();
    }

    /** 仅查询现有状态；不创建引擎、世界状态或新的后台任务。 */
    public static RiverPlanApi.Startup startupStatus(ServerLevel level) {
        WorldState state = STATES.get(level);
        if (state != null) return state.startup.snapshot();
        return level.getServer().isStopped()
                ? new RiverPlanApi.Startup(0, RiverPlanApi.Phase.STOPPED, "世界已停止")
                : new RiverPlanApi.Startup(0, RiverPlanApi.Phase.NOT_STARTED, "本世界尚无启动会话");
    }

    /** 只读当前世界的生命周期，不以可能属于其他世界的进度卡片充当预取许可。 */
    public static boolean speculativePrefetchAllowed(ServerLevel level) {
        var state = STATES.get(level);
        return state != null && state.startup.allowsSpeculativePrefetch();
    }

    /** 会话创建时绑定停止标志，逐列查询直接读标志，避免两次额外查表。 */
    public static BooleanSupplier planSessionActive(ServerLevel level) {
        var state = STATES.get(level);
        if (state != null) return () -> !state.closed && !level.getServer().isStopped();
        return () -> {
            var current = STATES.get(level);
            return (current == null || !current.closed) && !level.getServer().isStopped();
        };
    }

    public static int completedRadiusBlocks(ServerLevel level) {
        var state = STATES.get(level);
        return state != null && state.startup.snapshot().phase() == dev.streamsreflowing.api.RiverPlanApi.Phase.COMPLETE
                ? state.macroRadiusBlocks : 0;
    }

    /** 结果门属于河流发布方；保留旧 awaitStartup 签名以兼容已有调用者。 */
    public static void publishStartupReadiness(ServerLevel level) {
        WorldState state = STATES.get(level);
        if (state == null) {
            LOGGER.warn("STREAMS_STARTUP_NOT_READY: outcome=NOT_STARTED");
            return;
        }
        try {
            RiverStartupReadiness.Outcome outcome = state.startup.publishIfReady(() -> {
                int count = RiverReadinessBroadcast.publishReady(RiverReadinessBroadcast.PROVIDER_STREAMS);
                LOGGER.info("STREAMS_STARTUP_READY: subscribers={}", count);
            });
            // 禁用代表用户没有要求预热，不应永久挡住后续模组；日志与真实完成分开。
            if (outcome == RiverStartupReadiness.Outcome.DISABLED) {
                LOGGER.info("STREAMS_STARTUP_BYPASSED: prewarm disabled by configuration");
            } else if (outcome != RiverStartupReadiness.Outcome.COMPLETE) {
                LOGGER.warn("STREAMS_STARTUP_NOT_READY: outcome={}", outcome);
            }
        } catch (Throwable failure) {
            LOGGER.warn("Streams could not broadcast river readiness", unwrap(failure));
        }
    }

    public static void tick(MinecraftServer server) {
        StreamsPrewarmConfig config = StreamsPrewarmConfig.current();
        int preflight = StreamsRuntimeLoadPolicy.preflightThreads(config.startupSamplerThreads());
        StreamsSamplerModeController.setPreflightThreads(preflight);
        int generation = preflight > 0 ? 0 : StreamsRuntimeLoadPolicy.generationThreads(config.startupSamplerThreads());
        StreamsSamplerModeController.setGenerationThreads(generation);
        // 让沿线需求独占采样预算，停止追加玩家周边的普通预取。
        if (preflight > 0 || generation > 0) return;
        if (!config.enabled() || !config.runtimeEnabled() || config.runtimeRadiusChunks() <= 0) return;
        // 0.1.73：Chunky 独占仍每 tick 检查（及时让路）；普通游玩下负载探测与
        // 容量刷新降频到每 20 tick（约 1 秒）一次，消除每 tick 的反射+synchronized 微卡。
        long tick = SERVER_TICKS.incrementAndGet();
        if (StreamsSamplerModeController.isChunkyExclusive()) return;
        boolean refreshTick = tick % CAPACITY_REFRESH_TICKS == 0L;
        // 0.1.73：相位偏移 600 tick，把 60 秒扫描错开到 RoadWeaver 的半周期，
        // 避免两者同帧双重扫描（见 SCAN_PHASE_OFFSET 注释）。
        boolean scanDue = (tick + SCAN_PHASE_OFFSET) % config.runtimeScanIntervalTicks() == 0L;
        if (!scanDue && !refreshTick) return;
        int recommended = runtimePrefetchThreads();
        if (recommended <= 0) return;
        if (refreshTick) refreshRuntimeCapacity(recommended);
        ServerLevel level = server.overworld();
        if (!isOverworld(level)) return;
        try {
            WorldState state = STATES.computeIfAbsent(level, ignored -> new WorldState());
            // 队列未清空时每秒检查中心变动，传送后无需等到下一次整轮扫描。
            if (!scanDue && state.runtimeWork.pendingCount() == 0) return;
            List<RuntimeScan> scans = new ArrayList<>(level.players().size());
            boolean changed = state.playerCenters.keySet().removeIf(uuid -> !isOnline(level, uuid));
            boolean unfinished = changed;
            for (ServerPlayer player : level.players()) {
                var pos = player.chunkPosition();
                RuntimeScan previous = state.playerCenters.get(player.getUUID());
                RuntimeScan scan = RuntimeScan.at(previous,
                        pos.x, pos.z, config.runtimeRadiusChunks(), config.runtimeStrideChunks());
                if (scan != previous) {
                    state.playerCenters.put(player.getUUID(), scan);
                    changed = true;
                }
                scans.add(scan);
                if (!scan.complete) unfinished = true;
            }
            if (!scanDue && !changed) return;
            if (!unfinished && state.runtimeWork.retryCount() == 0) return;

            EngineContext context = context(level);
            if (context == null) return;
            Set<PlateKey> activeCoverage = new HashSet<>();
            // 多玩家按「已扫描中心」去重，避免重复枚举并排序板块。
            Map<Long, List<PlateRef>> platesByCenter = new HashMap<>();
            for (RuntimeScan scan : scans) {
                long center = chunkKey(scan.chunkX, scan.chunkZ);
                List<PlateRef> plates = platesByCenter.get(center);
                if (plates == null) {
                    plates = enumeratePlates(context,
                            scan.chunkX * 16 + 8, scan.chunkZ * 16 + 8, scan.radiusChunks);
                    platesByCenter.put(center, plates);
                    for (PlateRef plate : plates) activeCoverage.add(plate.key());
                }
            }
            StreamsSamplerModeController.ensureRuntimePlateCacheCapacity(activeCoverage.size());
            // 先合并所有玩家的范围，再腾出过期排队项占用的名额，当前轮即可提交新中心。
            state.runtimeWork.retainCoverage(activeCoverage);
            int scheduled = 0;
            for (RuntimeScan scan : scans) {
                List<PlateRef> plates = platesByCenter.get(chunkKey(scan.chunkX, scan.chunkZ));
                scheduled += scan.schedule(plates, state.runtimeWork, key -> isReady(context, key),
                        () -> RUNTIME_EXECUTOR.getQueue().size() + RUNTIME_EXECUTOR.getActiveCount(),
                        key -> scheduleRuntime(state, context, key));
            }
            if (scheduled > 0) {
                LOGGER.info("Streams runtime prewarm queued {} plate(s); queue={}, active={}, radius={} chunks.",
                        scheduled, RUNTIME_EXECUTOR.getQueue().size(),
                        RUNTIME_EXECUTOR.getActiveCount(), config.runtimeRadiusChunks());
            }
        } catch (Throwable failure) {
            LOGGER.warn("Streams runtime prewarm scan failed", unwrap(failure));
        }
    }

    public static void stop(MinecraftServer server) {
        StreamsSamplerModeController.setPreflightThreads(0);
        StreamsSamplerModeController.setGenerationThreads(0);
        ServerLevel level = server.overworld();
        WorldState state = level == null ? null : STATES.computeIfAbsent(level, ignored -> new WorldState());
        if (state != null) {
            state.closed = true;
            state.startup.stop();
            state.startupWork.close();
            state.runtimeWork.close();
            state.playerCenters.clear();
        }
        STARTUP_EXECUTOR.stop();
        resetSavingSession();
    }

    /** 一次保存拥有一个令牌，嵌套调用分别结清，关闭两次也不会消费别人的深度。 */
    public static SavingToken beginSaving() {
        synchronized (SAVING_GATE) {
            SAVING_DEPTH.incrementAndGet();
            return new SavingToken(savingGeneration);
        }
    }

    public static final class SavingToken implements AutoCloseable {
        private boolean closed;
        private final long generation;

        private SavingToken(long generation) { this.generation = generation; }

        @Override public void close() {
            synchronized (SAVING_GATE) {
                if (closed) return;
                closed = true;
                if (generation == savingGeneration) SAVING_DEPTH.decrementAndGet();
            }
        }
    }

    /** 世界切换独立结算保存窗口，旧世界的迟到 finally 不能归还新世界的令牌。 */
    public static void resetSavingSession() {
        synchronized (SAVING_GATE) {
            savingGeneration++;
            SAVING_DEPTH.set(0);
        }
    }

    static boolean isSaving() {
        return SAVING_DEPTH.get() > 0;
    }

    /** 推测预取共用运行期负载口径，已被区块明确请求的板块仍走独立需求通道。 */
    public static int runtimePrefetchThreads() {
        return isSaving() ? 0 : StreamsRuntimeLoadPolicy.recommendedThreads();
    }

    private static int scheduleRuntime(WorldState state, EngineContext context, PlateKey plate) {
        if (state.closed) return 0;
        return state.runtimeWork.submit(plate, RUNTIME_EXECUTOR, new RuntimePrewarmQueue.Access<PlateKey>() {
            @Override public boolean permit() {
                if (!StreamsRuntimeLoadPolicy.awaitPermit(() -> !state.closed)) return false;
                // 保存避让仍保留，但关闭会话也必须能终止这一层等待。
                while (!state.closed && isSaving() && !Thread.currentThread().isInterrupted()) {
                    LockSupport.parkNanos(StreamsRuntimeLoadPolicy.pauseNanos());
                    if (!StreamsRuntimeLoadPolicy.awaitPermit(() -> !state.closed)) return false;
                }
                return !state.closed && !Thread.currentThread().isInterrupted();
            }
            @Override public boolean ready(PlateKey key) { return isReady(context, key); }
            @Override public CompletableFuture<Void> completionIfClaimed(PlateKey key) {
                return context.engine().completionIfClaimed(key);
            }
            @Override public void build(PlateKey key) { context.engine().preparePlate(key, PlateSource.RUNTIME); }
            @Override public void retry(PlateKey key, RuntimePrewarmQueue.Reason reason,
                                        int attempt, long delayNanos, Throwable failure) {
                LOGGER.warn("【河流运行期预热延后重试】 plate={} reason={} attempt={} delayMs={} failure={}",
                        key, reason, attempt, TimeUnit.NANOSECONDS.toMillis(delayNanos),
                        failure == null ? "none" : unwrap(failure).toString());
            }
        });
    }

    private static void refreshRuntimeCapacity(int target) {
        // 0.1.69：加迟滞，消除 5⇄3 每秒振荡。
        //
        // 真机取证（2026-09-18）：日志里 `Streams Reflowing runtime adaptive capacity
        // changed` 在 15:59 一分钟内出现 40 次，全程 84 次，模式恒为 `5 -> 3` 与
        // `3 -> 5` 交替。根因是这里【没有任何防抖】—— 只要
        // StreamsRuntimeLoadPolicy.recommendedThreads() 的返回值变一次，就立刻
        // setCorePoolSize/setMaximumPoolSize/prestartAllCoreThreads，并反射调用
        // LowResGrid.setBackgroundThrottle。而那个返回值来自 chunky-autogen 的
        // recommendedStreamsWorkerThreads()，其逻辑是"升得慢（1.5s 才 +1）、降得快
        // （critical/pressured 立即降）"，于是负载轻微抖动就让容量在两个值之间
        // 高频横跳，每次横跳都要重建线程池并重排任务 —— 白白的调度开销，
        // 还让下游看到的能力值忽大忽小。
        //
        // 迟滞规则（两个方向都要持续一段时间才生效，且下降比上升更快响应）：
        //   · 上升：新值连续保持 RUNTIME_CAPACITY_RISE_HOLD_NANOS 才采纳（2s）
        //   · 下降：新值连续保持 RUNTIME_CAPACITY_FALL_HOLD_NANOS 才采纳（1s）
        // 期间若目标值变回当前值，直接取消待定变更，容量保持不动。
        // 注意：Chunky 独占/巡航等"必须立刻让路"的情形在上游
        // recommendedThreads() 里返回 0，走上面的 return，不受本迟滞影响。
        if (target != lastRuntimeCapacityTarget) {
            lastRuntimeCapacityTarget = target;
            lastRuntimeCapacityTargetSinceNanos = System.nanoTime();
        }
        synchronized (RUNTIME_EXECUTOR) {
            int current = RUNTIME_EXECUTOR.getMaximumPoolSize();
            if (current == target && RUNTIME_EXECUTOR.getCorePoolSize() == target) return;
            long held = System.nanoTime() - lastRuntimeCapacityTargetSinceNanos;
            long required = target > current
                    ? RUNTIME_CAPACITY_RISE_HOLD_NANOS
                    : RUNTIME_CAPACITY_FALL_HOLD_NANOS;
            if (held < required) return;
            if (target > current) {
                RUNTIME_EXECUTOR.setMaximumPoolSize(target);
                RUNTIME_EXECUTOR.setCorePoolSize(target);
            } else {
                RUNTIME_EXECUTOR.setCorePoolSize(target);
                RUNTIME_EXECUTOR.setMaximumPoolSize(target);
            }
            RUNTIME_EXECUTOR.prestartAllCoreThreads();
            StreamsSamplerModeController.setRuntimeAdaptiveThreads(target);
            LOGGER.info("Streams runtime prewarm capacity changed: {} -> {} owner(s), queue={}, active={}, heldMs={}.",
                    current, target, RUNTIME_EXECUTOR.getQueue().size(), RUNTIME_EXECUTOR.getActiveCount(),
                    held / 1_000_000L);
        }
    }

    private static List<PlateRef> enumeratePlates(EngineContext context, int centerX, int centerZ,
                                                   int radiusChunks) {
        double radiusBlocks = radiusChunks * 16.0D;
        double scale = context.plateScale();
        int minPlateX = floor((centerX - radiusBlocks - CHUNK_DEFER_MARGIN_BLOCKS) / scale) - 1;
        int maxPlateX = floor((centerX + radiusBlocks + CHUNK_DEFER_MARGIN_BLOCKS) / scale) + 1;
        int minPlateZ = floor((centerZ - radiusBlocks - CHUNK_DEFER_MARGIN_BLOCKS) / scale) - 1;
        int maxPlateZ = floor((centerZ + radiusBlocks + CHUNK_DEFER_MARGIN_BLOCKS) / scale) + 1;
        int centerPlateX = floor(centerX / scale);
        int centerPlateZ = floor(centerZ / scale);
        long width = (long) maxPlateX - minPlateX + 1L;
        long depth = (long) maxPlateZ - minPlateZ + 1L;
        long plateCount = width * depth;
        if (width <= 0L || depth <= 0L || plateCount > StreamsPrewarmConfig.MAX_PREWARM_PLATES) {
            throw new IllegalArgumentException("Streams prewarm radius would enumerate "
                    + plateCount + " plates; maximum is " + StreamsPrewarmConfig.MAX_PREWARM_PLATES
                    + ". Reduce the configured radius.");
        }
        List<PlateRef> plates = new ArrayList<>((int) plateCount);
        for (int plateZ = minPlateZ; plateZ <= maxPlateZ; plateZ++) {
            for (int plateX = minPlateX; plateX <= maxPlateX; plateX++) {
                PlateKey key = new PlateKey(plateX, plateZ);
                plates.add(new PlateRef(key, plateX, plateZ));
            }
        }
        plates.sort(Comparator
                .comparingInt((PlateRef p) -> Math.max(
                        Math.abs(p.x() - centerPlateX), Math.abs(p.z() - centerPlateZ)))
                .thenComparingInt(p -> square(p.x() - centerPlateX) + square(p.z() - centerPlateZ)));
        return plates;
    }

    private static EngineContext context(ServerLevel level) {
        RiverEngine engine = StreamsWorldgen.engine(level);
        if (engine == null) return null;
        double plateScale = engine.config().plateScale();
        if (!(plateScale > 0.0D)) throw new IllegalStateException("Invalid Streams plate scale " + plateScale);
        return new EngineContext(engine, plateScale);
    }

    /**
     * 运行期扫描用的就绪判定：只看内存缓存。
     *
     * <p>调用点在服务器线程上（tick / scheduleRuntime），这里绝不读盘；磁盘命中留给
     * 后台 owner 的 {@code networkFor}，行为与改动前一致。</p>
     */
    private static boolean isReady(EngineContext context, PlateKey plate) {
        return context.engine().isPlateReady(plate);
    }

    /**
     * 启动预热第一段专用的缓存状态探针，经 {@code RiverEngine.plateCacheState(PlateKey)} 查询：
     * {@code 0} = 缺（要建）、{@code 1} = 内存已就绪、{@code 2} = 本次从磁盘缓存读回。
     *
     * <p>缓存状态值和缺失时的重建处理保持不变。</p>
     */
    private static int plateState(EngineContext context, PlateKey plate) {
        return context.engine().plateCacheState(plate);
    }

    /**
     * 预热第一段：并行探测每块板的磁盘缓存。
     *
     * <p>命中时 {@code plateCacheState} 会把上一局落盘的产物读回内存，因此这些板既计入
     * alreadyReady，也不会进入第二段的构建队列。单块探测失败只当未命中，
     * 绝不让它打断整轮启动预热。</p>
     */
    private static int[] primePlateStates(EngineContext context, List<PlateRef> plates,
                                          ExecutorService executor, int workers, RiverStartupSession session) {
        int[] states = new int[plates.size()];
        session.submitPlates(executor, plates.size(), workers, slot -> {
            PlateKey key = plates.get(slot).key();
            try {
                states[slot] = plateState(context, key);
            } catch (Throwable failure) {
                states[slot] = 0;
            } finally {
                // 未命中也完成了探测，不能让检查计数永远卡在最后几块。
                session.cacheChecked(states[slot]);
            }
        }).join();
        return states;
    }

    /** 停服后关闭旧池，下次世界启动时再创建新池。 */
    static final class StartupExecutorPool {
        private ExecutorService executor;
        private int workers;

        synchronized ExecutorService get(int requestedWorkers) {
            if (executor != null && !executor.isShutdown() && workers == requestedWorkers) return executor;
            if (executor != null) executor.shutdown();
            workers = requestedWorkers;
            executor = Executors.newFixedThreadPool(requestedWorkers,
                    new NamedThreadFactory("Streams-Startup-Prewarm-", Thread.NORM_PRIORITY));
            return executor;
        }

        synchronized void stop() {
            if (executor == null) return;
            executor.shutdown();
            executor = null;
            workers = 0;
        }
    }

    private static boolean isOverworld(ServerLevel level) {
        return level != null && Level.OVERWORLD.equals(level.dimension());
    }

    private static boolean isOnline(ServerLevel level, UUID uuid) {
        for (ServerPlayer player : level.players()) {
            if (player.getUUID().equals(uuid)) return true;
        }
        return false;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }

    private static int square(int value) {
        return value * value;
    }

    private static long chunkKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    /** 每位玩家只保存扫描中心与进度。步长内沿用同一中心，保证排序后的板块下标稳定。 */
    static final class RuntimeScan {
        private final int chunkX;
        private final int chunkZ;
        private final int radiusChunks;
        private int next;
        private boolean complete;

        private RuntimeScan(int chunkX, int chunkZ, int radiusChunks) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.radiusChunks = radiusChunks;
        }

        static RuntimeScan at(RuntimeScan previous, int x, int z, int radius, int stride) {
            if (previous != null && previous.radiusChunks == radius
                    && Math.max(Math.abs(x - previous.chunkX), Math.abs(z - previous.chunkZ)) < stride) {
                return previous;
            }
            return new RuntimeScan(x, z, radius);
        }

        int schedule(List<PlateRef> plates, RuntimePrewarmQueue<PlateKey> work, Predicate<PlateKey> ready,
                     IntSupplier depth, ToIntFunction<PlateKey> submit) {
            int scheduled = 0;
            // 扫描范围可能大于内存缓存。已走过的板只补到期重试，避免 FIFO 淘汰后反复读盘。
            int start = work.retryCount() == 0 ? next : 0;
            int depthLimit = StreamsRuntimeLoadPolicy.queueLimit(MAX_RUNTIME_QUEUE_DEPTH);
            for (int index = start; index < plates.size(); index++) {
                PlateKey key = plates.get(index).key();
                if (index < next && !work.retryDue(key)) continue;
                if (ready.test(key)) {
                    work.acknowledgeReady(key);
                } else {
                    if (scheduled >= MAX_RUNTIME_PLATES_PER_SCAN || depth.getAsInt() >= depthLimit) break;
                    int result = submit.applyAsInt(key);
                    if (result < 0) break;
                    scheduled += result;
                }
                next = Math.max(next, index + 1);
            }
            complete = next == plates.size();
            return scheduled;
        }
    }

    private static long elapsedMillis(long started) {
        return (System.nanoTime() - started) / 1_000_000L;
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable current = failure;
        while (current instanceof CompletionException && current.getCause() != null) current = current.getCause();
        return current;
    }

    private record EngineContext(RiverEngine engine, double plateScale) {
    }

    record PlateRef(PlateKey key, int x, int z) {
    }

    private static final class WorldState {
        private final Map<UUID, RuntimeScan> playerCenters = new ConcurrentHashMap<>();
        private final RuntimePrewarmQueue<PlateKey> runtimeWork =
                new RuntimePrewarmQueue<>(RUNTIME_QUEUE_CAPACITY, System::nanoTime);
        private final RiverStartupReadiness startup = new RiverStartupReadiness();
        private final RiverStartupSession startupWork = new RiverStartupSession(
                StreamsSamplerModeController::enterInitialGeneration,
                StreamsSamplerModeController::exitInitialGeneration);
        private volatile int macroRadiusBlocks;
        private volatile boolean closed;
    }

    private static final class NamedThreadFactory implements ThreadFactory {
        private final String prefix;
        private final int priority;

        private NamedThreadFactory(String prefix, int priority) {
            this.prefix = prefix;
            this.priority = priority;
        }

        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, prefix + THREAD_ID.incrementAndGet());
            thread.setDaemon(true);
            thread.setPriority(priority);
            return thread;
        }
    }
}
