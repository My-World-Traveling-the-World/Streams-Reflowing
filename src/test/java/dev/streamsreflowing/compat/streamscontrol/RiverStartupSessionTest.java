package dev.streamsreflowing.compat.streamscontrol;

import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.plate.PlateSource;
import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 测试真实任务端口和进度组件；不借Minecraft启动结果推断会话清理正确。 */
class RiverStartupSessionTest {
    @AfterEach void clear() { StreamsStartupProgress.clear(); }

    @Test void highHeapLeavesOneOwnerThenRecoversWithoutLosingPlates() throws Exception {
        String heap = "plaincraft.autotune.heapPressure";
        String frame = "plaincraft.autotune.framePressure";
        String oldHeap = System.setProperty(heap, "3");
        String oldFrame = System.setProperty(frame, "3");
        var session = new RiverStartupSession(StreamsSamplerModeController::enterInitialGeneration,
                StreamsSamplerModeController::exitInitialGeneration);
        var first = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var rest = new CountDownLatch(19);
        var visits = new java.util.concurrent.atomic.AtomicIntegerArray(20);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            session.enter();
            assertEquals(1, StreamsSamplerModeController.desiredThreadLimit());
            var jobs = session.submitPlates(pool, 20, 4, slot -> {
                visits.incrementAndGet(slot);
                if (slot != 0) {
                    rest.countDown();
                    return;
                }
                first.countDown();
                try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException failure) { throw new AssertionError(failure); }
            });
            try {
                assertTrue(first.await(5, TimeUnit.SECONDS));
                assertEquals(19, rest.getCount());
                System.setProperty(heap, "0");
                assertEquals(StreamsPrewarmConfig.current().startupSamplerThreads(), StreamsSamplerModeController.desiredThreadLimit());
                assertTrue(rest.await(4, TimeUnit.SECONDS));
            } finally { release.countDown(); }
            jobs.join();
            for (int i = 0; i < 20; i++) assertEquals(1, visits.get(i));
        } finally {
            session.close();
            if (oldHeap == null) System.clearProperty(heap); else System.setProperty(heap, oldHeap);
            if (oldFrame == null) System.clearProperty(frame); else System.setProperty(frame, oldFrame);
        }
    }

    @Test void coldStartupBoundsBothQueuesAndAnEmptyBuildNeedsNoTasks() {
        var session = session(new AtomicInteger());
        session.enter();
        var queue = new ArrayDeque<Runnable>();
        var checked = new AtomicInteger();
        session.beginCache(144, 7);
        var probe = session.submitPlates(queue::add, 144, 7, slot -> {
            assertEquals(checked.getAndIncrement(), slot);
            session.cacheChecked(0);
        });
        assertEquals(7, queue.size());
        while (!queue.isEmpty()) queue.remove().run();
        probe.join();
        assertEquals(144, StreamsStartupProgress.snapshot().checkedPlates());

        session.progress(144, 0, 7);
        var build = session.submitPlates(queue::add, 144, 7, slot ->
                session.buildPlate(new PlateKey(slot, 0), () -> PlateSource.Result.BUILT));
        assertEquals(7, queue.size());
        while (!queue.isEmpty()) queue.remove().run();
        build.join();
        assertEquals(144, StreamsStartupProgress.snapshot().builtPlates());
        assertEquals(0, StreamsStartupProgress.snapshot().activeWorkers());
        session.submitPlates(queue::add, 0, 7, slot -> fail("全部就绪时无需建板")).join();
        assertTrue(queue.isEmpty());
        session.finish(true);
    }

    @Test void idleWorkerCanTakeAllRemainingPlatesWhileFirstBuildIsBlocked() throws Exception {
        var session = session(new AtomicInteger());
        session.enter();
        session.progress(9, 0, 2);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var remaining = new CountDownLatch(8);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var build = session.submitPlates(pool, 9, 2, slot -> {
                session.buildPlate(new PlateKey(slot, 0), () -> {
                    if (slot == 0) {
                        started.countDown();
                        try {
                            assertTrue(release.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            throw new AssertionError(e);
                        }
                    }
                    return PlateSource.Result.BUILT;
                });
                remaining.countDown();
            });
            try {
                assertTrue(started.await(3, TimeUnit.SECONDS));
                assertTrue(remaining.await(3, TimeUnit.SECONDS));
                assertFalse(build.isDone());
                assertEquals(8, StreamsStartupProgress.snapshot().completedPlates());
                assertEquals(new PlateKey(0, 0), StreamsStartupProgress.snapshot().slowestPlate());
            } finally {
                release.countDown();
            }
            build.get(3, TimeUnit.SECONDS);
            assertEquals(9, StreamsStartupProgress.snapshot().completedPlates());
        }
        session.finish(true);
    }

    @Test void failedPlatesAreCountedWithoutStrandingLaterWorkOrPublishingReady() {
        var session = session(new AtomicInteger());
        session.enter();
        session.progress(5, 0, 1);
        var gate = new RiverStartupReadiness();
        assertTrue(gate.begin());
        var build = session.submitPlates(Runnable::run, 5, 1, slot ->
                session.buildPlate(new PlateKey(slot, 0), () -> {
                    if (slot == 1 || slot == 3) throw new IllegalStateException("故障板 " + slot);
                    return PlateSource.Result.BUILT;
                }));
        gate.completeWhen(build.whenComplete((ignored, failure) -> session.finish(failure == null)));
        assertEquals(RiverStartupReadiness.Outcome.FAILED, gate.publishIfReady(() -> fail("失败不能发布")));
        assertTrue(gate.snapshot().reason().contains("故障板 1"));
        var snapshot = StreamsStartupProgress.snapshot();
        assertEquals(3, snapshot.completedPlates());
        assertEquals(2, snapshot.failedPlates());
        assertEquals(StreamsStartupProgress.Stage.FAILED, snapshot.stage());
    }

    @Test void closingDuringOnePlateStopsMoreClaimsAndCancelsQueuedWorkers() {
        var queue = new ArrayDeque<Runnable>();
        var session = session(new AtomicInteger());
        session.enter();
        var calls = new AtomicInteger();
        var batch = session.submitPlates(queue::add, 3, 2, slot -> {
            calls.incrementAndGet();
            session.close();
        });
        while (!queue.isEmpty()) queue.remove().run();
        assertTrue(batch.isCompletedExceptionally());
        assertEquals(1, calls.get());
    }

    @Test void lateOldCallbackCannotFinishOrAdvanceNewProgress() {
        var depth = new AtomicInteger();
        var old = session(depth);
        old.enter(); old.progress(1000, 0, 7); old.close();
        var fresh = session(depth);
        fresh.enter(); fresh.progress(20, 0, 3);
        assertEquals(-1, old.buildPlate(new PlateKey(0, 0), () -> fail("旧会话不能启动建板")));
        old.finish(true); old.close();
        var current = StreamsStartupProgress.snapshot();
        assertTrue(current.active());
        assertEquals(0, current.completedPlates());
        assertEquals(20, current.totalPlates());
        assertEquals(1, depth.get());
        fresh.finish(true);
        assertFalse(StreamsStartupProgress.isActive());
        assertEquals(20, StreamsStartupProgress.snapshot().completedPlates());
        assertEquals(0, depth.get());
    }

    @Test void overlappingOldFinishCannotClearNewOwner() {
        var depth = new AtomicInteger();
        var a = session(depth); a.enter(); a.progress(10, 0, 2);
        var b = session(depth); b.enter(); b.progress(30, 7, 3);
        a.beginCache(10, 2);
        a.progress(10, 0, 2);
        a.buildPlate(new PlateKey(0, 0), () -> PlateSource.Result.BUILT);
        a.finish(false); a.close();
        assertTrue(StreamsStartupProgress.isActive());
        assertEquals(7, StreamsStartupProgress.snapshot().completedPlates());
        assertEquals(30, StreamsStartupProgress.snapshot().totalPlates());
        assertEquals(1, depth.get());
        b.close(); assertEquals(0, depth.get());
    }

    @Test void successfulOldFinishCannotCompleteNewProgress() {
        var depth = new AtomicInteger();
        var a = session(depth); a.enter(); a.progress(10, 0, 2);
        var b = session(depth); b.enter(); b.progress(30, 7, 3);
        a.finish(true);
        assertTrue(StreamsStartupProgress.isActive());
        assertEquals(7, StreamsStartupProgress.snapshot().completedPlates());
        b.close(); assertEquals(0, depth.get());
    }

    @Test void closeCancelsQueuedWorkAndReleasesExactlyOnce() {
        var queue = new ArrayDeque<Runnable>();
        var depth = new AtomicInteger();
        var body = new AtomicInteger();
        var session = session(depth); session.enter(); session.enter();
        var a = session.submit(queue::add, body::incrementAndGet);
        var b = session.submit(queue::add, body::incrementAndGet);
        assertEquals(2, queue.size());
        session.close(); session.finish(true); session.close();
        while (!queue.isEmpty()) queue.remove().run();
        assertTrue(a.isCancelled()); assertTrue(b.isCancelled());
        assertEquals(0, body.get()); assertEquals(0, depth.get());
        assertThrows(RejectedExecutionException.class, () -> session.submit(Runnable::run, body::incrementAndGet));
    }

    @Test void alreadyRunningSharedBuildIsNotInterrupted() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var ended = new CountDownLatch(1);
        var depth = new AtomicInteger();
        var interrupted = new AtomicInteger();
        var session = session(depth); session.enter();
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            session.submit(executor, () -> {
                entered.countDown();
                try { assertTrue(release.await(3, TimeUnit.SECONDS)); }
                catch (InterruptedException e) { interrupted.incrementAndGet(); }
                finally { ended.countDown(); }
            });
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            session.close();
            assertEquals(0, depth.get());
            release.countDown();
            assertTrue(ended.await(3, TimeUnit.SECONDS));
            assertEquals(0, interrupted.get());
        } finally { release.countDown(); executor.shutdownNow(); }
    }

    @Test void stoppedStartupPoolIsRecreatedWithoutInterruptingSharedBuild() throws Exception {
        var pool = new StreamsPrewarmService.StartupExecutorPool();
        var previousExecutor = pool.get(1);
        var modeDepth = new AtomicInteger();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var ended = new CountDownLatch(1);
        var interrupted = new AtomicInteger();
        var session = session(modeDepth);
        java.util.concurrent.ExecutorService nextExecutor = null;
        try {
            session.enter();
            session.submit(previousExecutor, () -> {
                entered.countDown();
                try {
                    assertTrue(release.await(3, TimeUnit.SECONDS));
                } catch (InterruptedException failure) {
                    interrupted.incrementAndGet();
                    Thread.currentThread().interrupt();
                } finally {
                    ended.countDown();
                }
            });
            assertTrue(entered.await(3, TimeUnit.SECONDS));

            session.close();
            pool.stop();
            assertTrue(previousExecutor.isShutdown());
            assertEquals(0, modeDepth.get());
            assertFalse(ended.await(100, TimeUnit.MILLISECONDS));

            nextExecutor = pool.get(1);
            assertNotSame(previousExecutor, nextExecutor);
            assertEquals(7, nextExecutor.submit(() -> 7).get(3, TimeUnit.SECONDS));

            release.countDown();
            assertTrue(ended.await(3, TimeUnit.SECONDS));
            assertFalse(interrupted.get() > 0);
            assertTrue(previousExecutor.awaitTermination(3, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            session.close();
            pool.stop();
            if (nextExecutor != null) assertTrue(nextExecutor.awaitTermination(3, TimeUnit.SECONDS));
        }
    }

    @Test void failedWorkAndRepeatedCleanupDoNotPublishCompleteProgress() {
        var depth = new AtomicInteger();
        var session = session(depth); session.enter(); session.progress(3, 0, 1);
        CompletableFuture<Void> work = session.submit(Runnable::run, () -> { throw new IllegalStateException("故障注入"); });
        assertTrue(work.isCompletedExceptionally());
        session.finish(false); session.close(); session.finish(true);
        assertEquals(0, depth.get()); assertFalse(StreamsStartupProgress.isActive());
        assertEquals(0, StreamsStartupProgress.snapshot().totalPlates());
    }

    @Test void partialSubmissionFailureCancelsAlreadyQueuedTasks() {
        var queue = new ArrayDeque<Runnable>();
        var calls = new AtomicInteger();
        var depth = new AtomicInteger();
        var session = session(depth); session.enter();
        var first = session.submit(queue::add, calls::incrementAndGet);
        assertThrows(RejectedExecutionException.class, () -> session.submit(
                task -> { throw new RejectedExecutionException("队列拒绝"); }, calls::incrementAndGet));
        session.close();
        queue.remove().run();
        assertTrue(first.isCancelled()); assertEquals(0, calls.get()); assertEquals(0, depth.get());
    }

    @Test void releaseFailureStillClearsOwnedProgressAndDoesNotReleaseTwice() {
        var releases = new AtomicInteger();
        var session = new RiverStartupSession(() -> {}, () -> {
            releases.incrementAndGet(); throw new IllegalStateException("释放故障");
        });
        session.enter(); session.progress(2, 0, 1);
        assertThrows(IllegalStateException.class, session::close);
        session.close();
        assertEquals(1, releases.get()); assertFalse(StreamsStartupProgress.isActive());
    }

    private static RiverStartupSession session(AtomicInteger depth) {
        return new RiverStartupSession(depth::incrementAndGet, depth::decrementAndGet);
    }
}
