package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.Constants;
import dev.streamsreflowing.core.RiverEngine;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

/** 合并同一世界、同一区块的水流任务，等待依赖时保留所有请求者的完成通知。 */
final class FlowGridTasks {
    @FunctionalInterface
    interface Build {
        boolean run(boolean demand);
    }

    private record Key(RiverEngine engine, long chunk) {}
    private final Map<Key, Job> pending = new LinkedHashMap<>();

    private static final class Job {
        final Key key;
        final Build build;
        final Set<Runnable> callbacks = new LinkedHashSet<>();
        Executor executor;
        boolean demand;
        boolean parked;

        Job(Key key, boolean demand, Executor executor, Build build) {
            this.key = key;
            this.demand = demand;
            this.executor = executor;
            this.build = build;
        }
    }

    void submit(RiverEngine engine, long chunk, boolean demand, Executor executor,
                Build build, Runnable callback) {
        Job owner;
        synchronized (this) {
            Key key = new Key(engine, chunk);
            owner = pending.get(key);
            if (owner != null) {
                owner.demand |= demand;
                if (demand) owner.executor = executor;
                if (callback != null) owner.callbacks.add(callback);
                return;
            }
            owner = new Job(key, demand, executor, build);
            if (callback != null) owner.callbacks.add(callback);
            pending.put(key, owner);
        }
        dispatch(owner);
    }

    private void dispatch(Job job) {
        try {
            job.executor.execute(() -> run(job));
        } catch (RuntimeException rejected) {
            finish(job, rejected);
        }
    }

    private void run(Job job) {
        boolean demand;
        synchronized (this) {
            if (pending.get(job.key) != job) return;
            demand = job.demand;
        }
        try {
            if (job.key.engine().isClosed() || StreamPrefetcher.isServerStopping()) {
                finish(job, null);
                return;
            }
            if (!job.build.run(demand)) {
                synchronized (this) {
                    if (pending.get(job.key) != job) return;
                    // 被动扫描可能在执行中升级为玩家请求，升级后继续保留通知。
                    if (job.demand) {
                        job.parked = true;
                        return;
                    }
                }
            }
            finish(job, null);
        } catch (Throwable failure) {
            finish(job, failure);
        }
    }

    void retryPending(int maximum) {
        List<Job> retry = new ArrayList<>();
        synchronized (this) {
            for (Job job : pending.values()) {
                if (!job.parked) continue;
                job.parked = false;
                retry.add(job);
                if (retry.size() >= maximum) break;
            }
        }
        retry.forEach(this::dispatch);
    }

    private void finish(Job job, Throwable failure) {
        List<Runnable> callbacks;
        synchronized (this) {
            if (!pending.remove(job.key, job)) return;
            callbacks = List.copyOf(job.callbacks);
        }
        if (failure != null) {
            Constants.LOG.warn("水流网格任务失败，后续扫描可重试 chunk={}", job.key.chunk(), failure);
        }
        notifyCallbacks(callbacks);
    }

    void cancel(RiverEngine engine) {
        List<Runnable> callbacks = new ArrayList<>();
        synchronized (this) {
            pending.values().removeIf(job -> {
                if (engine != null && job.key.engine() != engine) return false;
                callbacks.addAll(job.callbacks);
                return true;
            });
        }
        notifyCallbacks(callbacks);
    }

    private static void notifyCallbacks(List<Runnable> callbacks) {
        for (Runnable callback : callbacks) {
            try {
                callback.run();
            } catch (Throwable failure) {
                Constants.LOG.warn("水流网格完成通知失败", failure);
            }
        }
    }

    synchronized int pendingCount() { return pending.size(); }
    synchronized boolean hasParked() {
        return pending.values().stream().anyMatch(job -> job.parked);
    }
}
