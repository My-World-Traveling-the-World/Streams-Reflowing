package dev.streamsreflowing.core.grid;

import dev.streamsreflowing.core.plate.PlateSource;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicIntegerArray;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RuntimeSamplerQueueTest {
    @Test void teleportLetsNewLookaheadPassAnOldRuntimePlateWithoutDroppingItsWork() throws Exception {
        var field = LowResGrid.class.getDeclaredField("e");
        field.setAccessible(true);
        var pool = (ThreadPoolExecutor) field.get(null);
        int core = pool.getCorePoolSize();
        int maximum = pool.getMaximumPoolSize();
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var order = new ArrayList<Integer>();
        var calls = new AtomicIntegerArray(2879);
        LowResGrid.setFocusPoints(new int[]{0, 0});
        throttleToOne(pool);
        try (var owners = Executors.newVirtualThreadPerTaskExecutor()) {
            var old = submit(owners, PlateSource.RUNTIME, () -> LowResGrid.parallelForUneven(calls.length(), index -> {
                if (index == 0) {
                    started.countDown();
                    try {
                        assertTrue(release.await(10, TimeUnit.SECONDS));
                    } catch (InterruptedException interrupted) {
                        throw new AssertionError(interrupted);
                    }
                }
                calls.incrementAndGet(index);
                order.add(index);
            }));
            Future<?> lookahead;
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                awaitQueue(pool, 1);
                LowResGrid.setFocusPoints(new int[]{-32000, 0});
                lookahead = owners.submit(() -> {
                    LowResGrid.enterBuildFocus(-32000, 0, PlateSource.LOOKAHEAD);
                    try {
                        LowResGrid.parallelFor(1, ignored -> order.add(-1));
                    } finally {
                        LowResGrid.exitBuildFocus();
                    }
                });
                awaitQueue(pool, 2);
            } finally {
                release.countDown();
            }
            lookahead.get(5, TimeUnit.SECONDS);
            old.get(5, TimeUnit.SECONDS);
        } finally {
            LowResGrid.setFocusPoints(null);
            pool.setMaximumPoolSize(Math.max(maximum, pool.getCorePoolSize()));
            pool.setCorePoolSize(core);
            pool.setMaximumPoolSize(maximum);
        }
        assertEquals(8, order.indexOf(-1));
        for (int i = 0; i < calls.length(); i++) assertEquals(1, calls.get(i));
    }

    @Test void runtimePlansYieldToPlayerViewWithinTwoRoundsAndFinishEveryBand() throws Exception {
        var field = LowResGrid.class.getDeclaredField("e");
        field.setAccessible(true);
        var pool = (ThreadPoolExecutor) field.get(null);
        int core = pool.getCorePoolSize();
        int maximum = pool.getMaximumPoolSize();
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicIntegerArray(513);
        var order = new ArrayList<Integer>();
        throttleToOne(pool);
        try (var owners = Executors.newVirtualThreadPerTaskExecutor()) {
            var plan = submit(owners, PlateSource.PLAN_API, () ->
                    LowResGrid.parallelForUneven(calls.length(), index -> {
                        if (index == 0) {
                            started.countDown();
                            try {
                                assertTrue(release.await(10, TimeUnit.SECONDS));
                            } catch (InterruptedException interrupted) {
                                throw new AssertionError(interrupted);
                            }
                        }
                        calls.incrementAndGet(index);
                        order.add(index);
                    }));
            Future<?> view;
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                awaitQueue(pool, 1);
                view = sample(owners, PlateSource.PLAYER_VIEW, order, -1);
                awaitQueue(pool, 2);
            } finally {
                release.countDown();
            }
            view.get(5, TimeUnit.SECONDS);
            plan.get(5, TimeUnit.SECONDS);
        } finally {
            pool.setMaximumPoolSize(Math.max(maximum, pool.getCorePoolSize()));
            pool.setCorePoolSize(core);
            pool.setMaximumPoolSize(maximum);
        }
        assertEquals(9, order.indexOf(-1), "当前九列结束即交给视野，后续道路行带按窗口提交");
        for (int i = 0; i < calls.length(); i++) assertEquals(1, calls.get(i));
    }

    @Test void oneSamplerServesAllOwnersAndBoundedPriorityDoesNotStarveTheOldPlate() throws Exception {
        var field = LowResGrid.class.getDeclaredField("e");
        field.setAccessible(true);
        var pool = (ThreadPoolExecutor) field.get(null);
        int core = pool.getCorePoolSize();
        int maximum = pool.getMaximumPoolSize();
        var blocked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var order = new ArrayList<Integer>();
        var calls = new AtomicIntegerArray(65);
        var pending = new ArrayList<Future<?>>();
        throttleToOne(pool);
        try (var owners = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                pending.add(submit(owners, PlateSource.RUNTIME, () -> LowResGrid.parallelFor(1, index -> {
                    blocked.countDown();
                    try {
                        assertTrue(release.await(10, TimeUnit.SECONDS));
                    } catch (InterruptedException interrupted) {
                        throw new AssertionError(interrupted);
                    }
                })));
                assertTrue(blocked.await(5, TimeUnit.SECONDS));
                pending.add(sample(owners, PlateSource.RUNTIME, order, 0));
                awaitQueue(pool, 1);
                pending.add(sample(owners, PlateSource.LOOKAHEAD, order, 1));
                awaitQueue(pool, 2);
                pending.add(sample(owners, PlateSource.PLAYER_VIEW, order, 2));
                awaitQueue(pool, 3);
                for (int i = 3; i < 100; i++) {
                    pending.add(sample(owners, PlateSource.LOOKAHEAD, order, i));
                }
                awaitQueue(pool, 100);
                pending.add(submit(owners, PlateSource.RUNTIME, () ->
                        LowResGrid.parallelForUneven(calls.length(), calls::incrementAndGet)));
                awaitQueue(pool, 102);
                assertTrue(order.isEmpty(), "采样者繁忙时，其他建板线程必须等待同一份预算");
            } finally {
                release.countDown();
            }
            for (var task : pending) task.get(5, TimeUnit.SECONDS);
        } finally {
            pool.setMaximumPoolSize(Math.max(maximum, pool.getCorePoolSize()));
            pool.setCorePoolSize(core);
            pool.setMaximumPoolSize(maximum);
        }
        assertEquals(List.of(2, 1), order.subList(0, 2));
        assertTrue(order.indexOf(0) >= 2 && order.indexOf(0) < 99, "远板应先于持续提交的新前瞻完成");
        for (int i = 0; i < calls.length(); i++) assertEquals(1, calls.get(i));
    }

    private static Future<?> sample(ExecutorService owners, PlateSource source, List<Integer> order, int index) {
        return submit(owners, source, () -> LowResGrid.parallelFor(1, ignored -> {
            assertEquals("streamsreflowing-sampler", Thread.currentThread().getName());
            LowResGrid.parallelFor(1, nested -> order.add(index));
        }));
    }

    private static Future<?> submit(ExecutorService owners, PlateSource source, Runnable sample) {
        return owners.submit(() -> {
            LowResGrid.enterBuildFocus(0, 0, source);
            try {
                sample.run();
            } finally {
                LowResGrid.exitBuildFocus();
            }
        });
    }

    private static void throttleToOne(ThreadPoolExecutor pool) {
        LowResGrid.setBackgroundThrottle(0);
        // setMaximumPoolSize 发出缩容请求后，原有的空闲工人可能尚未退出。
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (pool.getPoolSize() > 1 && System.nanoTime() < end) Thread.yield();
        assertTrue(pool.getPoolSize() <= 1);
        assertEquals(1, pool.getMaximumPoolSize());
    }

    private static void awaitQueue(ThreadPoolExecutor pool, int expected) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (pool.getQueue().size() < expected && System.nanoTime() < end) Thread.yield();
        assertEquals(expected, pool.getQueue().size());
    }
}
