package dev.streamsreflowing.compat.streamscontrol;

import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.plate.PlateSource;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/** 每轮拥有启动任务和模式租约；停止只撤销自己的工作，不能清理下个世界的进度。 */
final class RiverStartupSession {
    private final Runnable acquireMode;
    private final Runnable releaseMode;
    private final Set<CompletableFuture<Void>> tasks = new HashSet<>();
    private boolean entered;
    private boolean initialized;
    private long startedNanos;
    private boolean closed;
    private boolean finished;
    private int completed;
    private int restored;
    private int built;

    RiverStartupSession(Runnable acquireMode, Runnable releaseMode) {
        this.acquireMode = acquireMode;
        this.releaseMode = releaseMode;
    }

    synchronized long initialize() {
        if (closed || finished) throw new IllegalStateException("河流预热会话已经结束");
        if (!initialized) {
            startedNanos = StreamsStartupProgress.initialize(this);
            initialized = true;
        }
        return startedNanos;
    }

    synchronized void enter() {
        if (closed || finished) throw new IllegalStateException("河流预热会话已经结束");
        if (entered) return;
        initialize();
        acquireMode.run();
        entered = true;
    }

    synchronized void beginCache(int total, int workers) {
        if (!closed && !finished) StreamsStartupProgress.beginCache(this, total, workers);
    }

    synchronized void cacheChecked(int state) {
        if (closed || finished) return;
        if (state == RiverEngine.PLATE_RESTORED) restored++;
        StreamsStartupProgress.cacheChecked(this, state != RiverEngine.PLATE_MISSING, restored);
    }

    /** 从执行开始计时，出错也先结清这块板再让 Future 通知整轮，避免遗漏最后一项失败。 */
    int buildPlate(PlateKey plate, Supplier<PlateSource.Result> work) {
        synchronized (this) {
            if (closed || finished) return -1;
            StreamsStartupProgress.buildStarted(this, plate);
        }
        PlateSource.Result result = null;
        int done;
        try {
            result = work.get();
        } finally {
            done = completedBuild(plate, result);
        }
        return done;
    }

    private synchronized int completedBuild(PlateKey plate, PlateSource.Result result) {
        if (closed || finished) return -1;
        if (result == PlateSource.Result.BUILT) built++;
        if (result == PlateSource.Result.RESTORED) restored++;
        int done = result == null ? -1 : ++completed;
        StreamsStartupProgress.buildFinished(this, plate, done, restored, built);
        return done;
    }

    synchronized int restored() { return restored; }
    synchronized int built() { return built; }

    synchronized void progress(int total, int ready, int workers) {
        if (closed || finished) return;
        completed = ready;
        StreamsStartupProgress.begin(this, total, ready, workers);
    }

    /** 每阶段只排入工人数个任务，空闲工人按原先的板块顺序继续领取。 */
    CompletableFuture<Void> submitPlates(Executor executor, int count, int workers, IntConsumer work) {
        if (workers <= 0) throw new IllegalArgumentException("河流预热工人数必须为正数");
        class Batch implements Runnable {
            private int next;
            private int running;

            private int claim() {
                synchronized (RiverStartupSession.this) {
                    while (!closed && !finished && next < count) {
                        if (running < StreamsRuntimeLoadPolicy.startupLimit(workers)) {
                            running++;
                            return next++;
                        }
                        try {
                            // Recheck increases even if the only running plate is a long flood fill.
                            RiverStartupSession.this.wait(250);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new java.util.concurrent.CancellationException("河流预热等待已中断");
                        }
                    }
                    return -1;
                }
            }

            @Override public void run() {
                Throwable firstFailure = null;
                while (true) {
                    int slot = claim();
                    if (slot < 0) break;
                    try {
                        work.accept(slot);
                    } catch (RuntimeException | LinkageError failure) {
                        // 一块板失败仍要结算其余板块，最后由整轮结果门阻止发布。
                        if (firstFailure == null) firstFailure = failure;
                    } finally {
                        synchronized (RiverStartupSession.this) {
                            running--;
                            RiverStartupSession.this.notifyAll();
                        }
                    }
                }
                if (firstFailure != null) throw new CompletionException(firstFailure);
            }
        }
        var batch = new Batch();
        var jobs = new CompletableFuture<?>[Math.min(count, workers)];
        for (int i = 0; i < jobs.length; i++) jobs[i] = submit(executor, batch);
        return CompletableFuture.allOf(jobs);
    }

    synchronized CompletableFuture<Void> submit(Executor executor, Runnable body) {
        if (closed || finished) throw new RejectedExecutionException("河流预热会话已经关闭");
        CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
            // 已在执行的引擎构建可被别处共享；仅阻止尚未开始的任务，不打断共享构建。
            synchronized (this) {
                if (closed || finished) return;
                StreamsStartupProgress.workerStarted(this);
            }
            try {
                body.run();
            } finally {
                StreamsStartupProgress.workerFinished(this);
            }
        }, executor);
        tasks.add(future);
        future.whenComplete((ignored, failure) -> {
            synchronized (this) { tasks.remove(future); }
        });
        return future;
    }

    synchronized void finish(boolean success) {
        if (closed || finished) return;
        finished = true;
        boolean released = false;
        try {
            release();
            released = true;
        } finally {
            // 释放失败也属于失败，不能把清理异常显示成完成。
            if (success && released) StreamsStartupProgress.finish(this);
            else StreamsStartupProgress.fail(this);
        }
    }

    /** 初始化异常同样撤销未开始任务，但留下失败卡片而不是悄悄消失。 */
    synchronized void failAndClose() {
        close(true);
    }

    synchronized void close() { close(false); }

    private void close(boolean failed) {
        // 初始化失败保留卡片，但世界停止时仍须按所有者清理它。
        if (closed) {
            if (!failed) StreamsStartupProgress.clear(this);
            return;
        }
        closed = true;
        notifyAll();
        // 先置关闭再撤销Future；同步触发的allOf回调不能再次释放本会话租约。
        for (var task : Set.copyOf(tasks)) task.cancel(false);
        tasks.clear();
        try {
            release();
        } finally {
            if (failed) StreamsStartupProgress.fail(this);
            else StreamsStartupProgress.clear(this);
        }
    }

    private void release() {
        if (!entered) return;
        entered = false;
        releaseMode.run();
    }
}
