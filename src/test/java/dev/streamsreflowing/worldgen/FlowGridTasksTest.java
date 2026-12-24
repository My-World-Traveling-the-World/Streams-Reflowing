package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.config.StreamsConfig;
import java.util.ArrayDeque;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 直接控制生产任务队列的执行时机，核对合并、拒绝、依赖重试和世界关闭。 */
class FlowGridTasksTest {
    private static RiverEngine engine() {
        return new RiverEngine(41, StreamsConfig.defaults(), (x, z) -> fail("队列测试不采样"));
    }

    @Test void passiveOwnerIsPromotedAndAllDistinctCallbacksFinishOnce() {
        var queue = new FlowGridTasks();
        var worker = new ArrayDeque<Runnable>();
        var builds = new AtomicInteger();
        var callbacks = new AtomicInteger();
        var engine = engine();
        try {
            queue.submit(engine, 7, false, worker::add, demand -> {
                assertTrue(demand, "已排队的被动任务必须看到玩家需求升级");
                builds.incrementAndGet();
                return true;
            }, null);
            Runnable repeated = callbacks::incrementAndGet;
            queue.submit(engine, 7, true, worker::add, demand -> fail("只执行首个拥有者"), repeated);
            queue.submit(engine, 7, true, worker::add, demand -> false, repeated);
            queue.submit(engine, 7, true, worker::add, demand -> false,
                    () -> callbacks.addAndGet(10));
            assertEquals(1, worker.size());
            worker.remove().run();
            assertEquals(1, builds.get());
            assertEquals(11, callbacks.get());
            assertEquals(0, queue.pendingCount());
        } finally { engine.close(); }
    }

    @Test void dependencyWaitKeepsCallbacksAndCannotQueueTwoRetries() {
        var queue = new FlowGridTasks();
        var worker = new ArrayDeque<Runnable>();
        var builds = new AtomicInteger();
        var callbacks = new AtomicInteger();
        var engine = engine();
        try {
            queue.submit(engine, 3, true, worker::add,
                    demand -> builds.incrementAndGet() > 1, callbacks::incrementAndGet);
            worker.remove().run();
            assertTrue(queue.hasParked());
            queue.submit(engine, 3, true, worker::add, demand -> false,
                    () -> callbacks.addAndGet(10));
            queue.retryPending(12);
            queue.retryPending(12);
            assertEquals(1, worker.size());
            assertEquals(0, callbacks.get());
            worker.remove().run();
            assertEquals(2, builds.get());
            assertEquals(11, callbacks.get());
            assertEquals(0, queue.pendingCount());
        } finally { engine.close(); }
    }

    @Test void rejectedSubmissionAndFailedBuildReleaseTheKeyForRetry() {
        var queue = new FlowGridTasks();
        var completed = new AtomicInteger();
        var builds = new AtomicInteger();
        var engine = engine();
        try {
            queue.submit(engine, 3, true, task -> { throw new RejectedExecutionException("拒绝"); },
                    demand -> fail("未接收的任务不得执行"), completed::incrementAndGet);
            assertEquals(0, queue.pendingCount());
            assertEquals(1, completed.get());
            queue.submit(engine, 3, true, Runnable::run,
                    demand -> { builds.incrementAndGet(); throw new IllegalStateException("构建失败"); },
                    completed::incrementAndGet);
            assertEquals(0, queue.pendingCount());
            queue.submit(engine, 3, true, Runnable::run,
                    demand -> { builds.incrementAndGet(); return true; }, completed::incrementAndGet);
            assertEquals(2, builds.get());
            assertEquals(3, completed.get());
            assertEquals(0, queue.pendingCount());
        } finally { engine.close(); }
    }

    @Test void closedWorldAndLateOldTaskCannotConsumeNewWorldOwner() {
        var queue = new FlowGridTasks();
        var worker = new ArrayDeque<Runnable>();
        var completed = new AtomicInteger();
        var old = engine();
        var current = engine();
        try {
            queue.submit(old, 3, true, worker::add, demand -> fail("关闭世界不得再构建"),
                    completed::incrementAndGet);
            old.close();
            queue.cancel(old);
            assertEquals(1, completed.get());
            queue.submit(current, 3, true, worker::add, demand -> true, completed::incrementAndGet);
            worker.remove().run();
            assertEquals(1, queue.pendingCount(), "旧任务退出不得移除同坐标的新世界任务");
            worker.remove().run();
            assertEquals(2, completed.get());
            assertEquals(0, queue.pendingCount());
        } finally { old.close(); current.close(); }
    }

    @Test void closingAllParkedWorkNotifiesOnceAndForbidsLateRetry() {
        var queue = new FlowGridTasks();
        var completed = new AtomicInteger();
        var engine = engine();
        try {
            queue.submit(engine, 4, true, Runnable::run, demand -> false, completed::incrementAndGet);
            assertTrue(queue.hasParked());
            queue.cancel(null);
            queue.retryPending(12);
            assertEquals(1, completed.get());
            assertEquals(0, queue.pendingCount());
        } finally { engine.close(); }
    }
}
