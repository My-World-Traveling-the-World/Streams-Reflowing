package dev.streamsreflowing.core.river;

import dev.streamsreflowing.core.grid.LowResGrid;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StartupFloodQueueTest {
    @Test
    void firstStartupWaveCanPassRecentBandsButOldWorkKeepsItsTurn() throws Exception {
        int width = LowResGrid.samplerFullWidth();
        if (width == 1) {
            var caller = Thread.currentThread();
            new SingleLevelSamples((x, z) -> 42).sampleWave(2, group -> assertSame(caller, Thread.currentThread()));
            return;
        }
        var field = LowResGrid.class.getDeclaredField("e");
        field.setAccessible(true);
        var pool = (ThreadPoolExecutor) field.get(null);
        int savedWidth = pool.getCorePoolSize();
        int savedMax = pool.getMaximumPoolSize();
        LowResGrid.setBackgroundThrottle(4);
        var occupied = new CountDownLatch(width);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        try (var owners = Executors.newVirtualThreadPerTaskExecutor()) {
            var blocker = owners.submit(() -> LowResGrid.parallelFor(width, index -> {
                occupied.countDown();
                try {
                    assertTrue(release.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    throw new AssertionError(interrupted);
                }
            }));
            try {
                assertTrue(occupied.await(5, TimeUnit.SECONDS));
                owners.submit(() -> LowResGrid.parallelFor(width, i -> calls.incrementAndGet()));
                awaitQueued(pool, width);
                Runnable oldest = pool.getQueue().element();
                owners.submit(() -> LowResGrid.parallelForUneven(width, i -> calls.incrementAndGet(), true));
                awaitQueued(pool, 2 * width);
                assertSame(oldest, pool.getQueue().element(), "非开局任务仍按入队顺序");
                enqueueStartupWave(owners, width, calls, 1);
                awaitQueued(pool, 3 * width);
                assertNotSame(oldest, pool.getQueue().element(), "首圈不应排在整板行带之后");
                for (int i = 0; i < 13; i++) {
                    owners.submit(() -> LowResGrid.parallelFor(width, group -> calls.incrementAndGet()));
                }
                awaitQueued(pool, 16 * width);
                enqueueStartupWave(owners, width, calls, 9);
                awaitQueued(pool, 17 * width);
                // 只读队列快照，首圈之后的第一份应是已等满 16 个池宽的普通行带。
                var order = new PriorityQueue<>(pool.getQueue());
                for (int i = 0; i < width; i++) order.remove();
                assertSame(oldest, order.element(), "旧行带应先于持续到达的新圈执行");
            } finally {
                release.countDown();
            }
            blocker.get(5, TimeUnit.SECONDS);
        } finally {
            pool.setMaximumPoolSize(Math.max(savedMax, pool.getCorePoolSize()));
            pool.setCorePoolSize(savedWidth);
            pool.setMaximumPoolSize(savedMax);
        }
        assertEquals(17 * width, calls.get());
    }

    private static void enqueueStartupWave(ExecutorService owners, int width, AtomicInteger calls, int wave) {
        owners.submit(() -> {
            Thread.currentThread().setName("Streams-Startup-Prewarm-test");
            var samples = new SingleLevelSamples((x, z) -> 42);
            for (int i = 0; i < wave; i++) samples.leaks(List.of(), 0, null, null, 60);
            samples.sampleWave(width, group -> calls.incrementAndGet());
        });
    }

    private static void awaitQueued(ThreadPoolExecutor pool, int bands) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (pool.getQueue().size() < bands && System.nanoTime() < deadline) Thread.yield();
        assertEquals(bands, pool.getQueue().size());
    }
}
