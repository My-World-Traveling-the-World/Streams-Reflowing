package dev.streamsreflowing.core;

import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 异常、关闭和中断都必须结束首次校准的等待，并允许后继请求重新认领。 */
class RiverCalibrationLifecycleTest {
    @Test void interruptingWaiterCancelsItsCalibrationWithoutStealingOwnership() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var engine = new RiverEngine(41, StreamsConfig.defaults(16, 1, 128, 0, 0),
                sampler(entered, release, new AtomicBoolean(true)));
        var workers = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "河流中断回归拥有者");
            thread.setDaemon(true);
            return thread;
        });
        var started = new CountDownLatch(1);
        var done = new CountDownLatch(1);
        var caught = new java.util.concurrent.atomic.AtomicReference<Throwable>();
        var interrupted = new AtomicBoolean();
        Thread waiter = new Thread(() -> {
            try {
                started.countDown();
                calibrate(engine, 2048, 2048);
                caught.set(new AssertionError("中断请求不应接着校准"));
            } catch (Throwable failure) {
                caught.set(failure);
                interrupted.set(Thread.currentThread().isInterrupted());
            } finally {
                done.countDown();
            }
        }, "河流中断回归等待者");
        waiter.setDaemon(true);
        try {
            workers.submit(() -> calibrate(engine, 0, 0));
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            waiter.start();
            assertTrue(started.await(3, TimeUnit.SECONDS));
            waiter.interrupt();
            assertTrue(done.await(3, TimeUnit.SECONDS));
            assertInstanceOf(CancellationException.class, caught.get());
            assertTrue(interrupted.get(), "中断标记必须保留给上游");
        } finally {
            release.countDown();
            engine.close();
            waiter.interrupt();
            workers.shutdownNow();
        }
    }

    @Test void failedOwnerReleasesCalibrationSoAnotherPlateCanRetry() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var first = new AtomicBoolean(true);
        TerrainSampler sampler = sampler(entered, release, first);
        var engine = new RiverEngine(41, StreamsConfig.defaults(16, 1, 128, 0, 0), sampler);
        var workers = Executors.newFixedThreadPool(2, task -> {
            Thread thread = new Thread(task, "河流校准回归");
            thread.setDaemon(true);
            return thread;
        });
        try {
            var owner = workers.submit(() -> calibrate(engine, 0, 0));
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            var waiterStarted = new CountDownLatch(1);
            var waiter = workers.submit(() -> {
                waiterStarted.countDown();
                return calibrate(engine, 2048, 2048);
            });
            assertTrue(waiterStarted.await(3, TimeUnit.SECONDS));
            release.countDown();
            assertInstanceOf(IllegalStateException.class,
                    assertThrows(ExecutionException.class, () -> owner.get(3, TimeUnit.SECONDS)).getCause());
            assertNotNull(waiter.get(5, TimeUnit.SECONDS), "原 owner 异常后后继应重新认领并完成");
            assertNotNull(calibrate(engine, 4096, 4096));
        } finally {
            release.countDown();
            engine.close();
            workers.shutdownNow();
        }
    }

    @Test void closingEngineReleasesWaiterAndPreventsCalibrationPublication() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var first = new AtomicBoolean(true);
        var engine = new RiverEngine(41, StreamsConfig.defaults(16, 1, 128, 0, 0),
                sampler(entered, release, first));
        var persisted = new java.util.concurrent.atomic.AtomicInteger();
        engine.setEstCostPersist(value -> persisted.incrementAndGet());
        var workers = Executors.newFixedThreadPool(2, task -> {
            Thread thread = new Thread(task, "河流关闭回归");
            thread.setDaemon(true);
            return thread;
        });
        try {
            var owner = workers.submit(() -> calibrate(engine, 0, 0));
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            var waiter = workers.submit(() -> calibrate(engine, 2048, 2048));
            engine.close();
            assertInstanceOf(CancellationException.class,
                    assertThrows(ExecutionException.class, () -> waiter.get(3, TimeUnit.SECONDS)).getCause());
            release.countDown();
            assertThrows(ExecutionException.class, () -> owner.get(3, TimeUnit.SECONDS));
            assertEquals(0, persisted.get());
            assertThrows(CancellationException.class, () -> calibrate(engine, 4096, 4096));
        } finally {
            release.countDown();
            engine.close();
            workers.shutdownNow();
        }
    }

    private static TerrainSampler sampler(CountDownLatch entered, CountDownLatch release,
                                          AtomicBoolean first) {
        return new TerrainSampler() {
            @Override public boolean hasEstimate() { return true; }
            @Override public double height(int x, int z) {
                if (first.compareAndSet(true, false)) {
                    entered.countDown();
                    try {
                        if (!release.await(5, TimeUnit.SECONDS)) {
                            throw new AssertionError("回归没有释放首次校准");
                        }
                    } catch (InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        throw new CancellationException("回归采样已取消");
                    }
                    throw new IllegalStateException("首次地形采样失败");
                }
                return 80;
            }
            @Override public double estimate(int x, int z) { return 80; }
        };
    }

    private static TerrainSampler calibrate(RiverEngine engine, int x, int z) {
        try {
            Method method = RiverEngine.class.getDeclaredMethod("d",
                    dev.streamsreflowing.core.plate.PlateKey.class);
            method.setAccessible(true);
            return (TerrainSampler) method.invoke(engine, engine.plateAt(x, z));
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failure.getCause() instanceof Error error) throw error;
            throw new AssertionError(failure.getCause());
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }
}
