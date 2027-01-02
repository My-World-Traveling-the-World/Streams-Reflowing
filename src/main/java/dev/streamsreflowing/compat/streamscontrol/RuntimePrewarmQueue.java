package dev.streamsreflowing.compat.streamscontrol;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** 单世界的在途去重与有界退避；失败不再依赖玩家移动才能重新取得调度机会。 */
final class RuntimePrewarmQueue<K> {
    enum Reason { FAILED, WITHDRAWN, REJECTED }
    interface Access<K> {
        boolean permit();
        boolean ready(K key);
        default CompletableFuture<Void> completionIfClaimed(K key) { return null; }
        void build(K key);
        void retry(K key, Reason reason, int attempt, long delayNanos, Throwable failure);
    }
    private record Retry(int attempt, long after) {}
    /** 以任务身份核对迟到的回调。玩家往返后，同一板的两次认领可以有相同的重试次数。 */
    private final class Job implements Runnable {
        final K key;
        final int attempt;
        final Executor executor;
        final Access<K> access;
        boolean building;
        boolean covered = true;

        Job(K key, int attempt, Executor executor, Access<K> access) {
            this.key = key;
            this.attempt = attempt;
            this.executor = executor;
            this.access = access;
        }

        @Override public void run() {
            Reason reason = Reason.WITHDRAWN;
            Throwable failure = null;
            CompletableFuture<Void> shared = null;
            try {
                synchronized (RuntimePrewarmQueue.this) {
                    if (!covered || closed) return;
                }
                if (!access.permit()) return;
                synchronized (RuntimePrewarmQueue.this) {
                    if (!covered || closed) return;
                    building = true;
                }
                reason = Reason.FAILED;
                if (!access.ready(key)) {
                    shared = access.completionIfClaimed(key);
                    if (shared == null) access.build(key);
                }
                reason = null;
            } catch (RuntimeException | LinkageError problem) {
                reason = Reason.FAILED;
                failure = problem;
            } finally {
                if (shared == null) complete(this, reason, failure);
                else shared.whenComplete((ignored, error) ->
                        complete(this, error == null ? null : Reason.FAILED, error));
            }
        }
    }
    private final Map<K, Job> pending = new LinkedHashMap<>();
    private final Map<K, Retry> retries = new LinkedHashMap<>();
    private final int capacity;
    private final LongSupplier clock;
    private boolean closed;

    RuntimePrewarmQueue(int capacity, LongSupplier clock) {
        if (capacity <= 0) throw new IllegalArgumentException("重试容量必须为正数");
        this.capacity = capacity;
        this.clock = clock;
    }

    int submit(K key, Executor executor, Access<K> access) {
        Job job;
        synchronized (this) {
            Retry retry = retries.get(key);
            if (closed || pending.containsKey(key)
                    || retry != null && clock.getAsLong() - retry.after() < 0) return 0;
            job = new Job(key, retry == null ? 1 : Math.min(64, retry.attempt() + 1), executor, access);
            // 认领后由在途任务保管重试次数。排队期间不再唤醒同一范围内的静止玩家。
            if (retry != null) retries.remove(key);
            pending.put(key, job);
        }
        try {
            executor.execute(job);
            return 1;
        } catch (RejectedExecutionException failure) {
            complete(job, Reason.REJECTED, failure);
            return -1;
        }
    }

    private void complete(Job job, Reason reason, Throwable failure) {
        long delay;
        synchronized (this) {
            // 关闭或替换后的迟到任务不能重新写入本世界队列。
            if (!pending.remove(job.key, job) || closed || !job.covered) return;
            if (reason == null) return;
            delay = TimeUnit.SECONDS.toNanos(Math.min(60, 1L << Math.min(6, job.attempt - 1)));
            retries.put(job.key, new Retry(job.attempt, clock.getAsLong() + delay));
            while (retries.size() > capacity) retries.remove(retries.keySet().iterator().next());
        }
        // 端口会使扫描中心失效；即使容量淘汰了旧重试，下一轮仍能重新检查它。
        job.access.retry(job.key, reason, job.attempt, delay, failure);
    }

    synchronized boolean retryDue(K key) {
        Retry retry = retries.get(key);
        return !closed && retry != null && clock.getAsLong() - retry.after() >= 0;
    }

    /** 区块生成或其他按需请求已补齐该板，撤销旧的退避记录。 */
    synchronized void acknowledgeReady(K key) {
        retries.remove(key);
    }

    synchronized void retainCoverage(Set<K> coverage) {
        retries.keySet().retainAll(coverage);
        // 只撤销运行期排队和等待许可的任务。已开工的板可能正被区块或其他玩家共享。
        pending.values().removeIf(job -> {
            job.covered = coverage.contains(job.key);
            if (job.covered || job.building) return false;
            if (job.executor instanceof ThreadPoolExecutor pool) pool.remove(job);
            return true;
        });
    }

    synchronized int pendingCount() { return pending.size(); }
    synchronized int retryCount() { return retries.size(); }
    synchronized void close() {
        closed = true;
        retainCoverage(Set.of());
        pending.clear();
    }
}
