package dev.streamsreflowing.fabric.mixin;

import dev.streamsreflowing.compat.streamscontrol.StreamsSamplerModeController;
import dev.streamsreflowing.core.grid.LowResGrid;
import java.lang.management.ManagementFactory;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import static org.junit.jupiter.api.Assertions.*;

/** 线程优先级由实际线程工厂保证，调整并发数无需访问 JDK 私有线程集合。 */
class StreamsSamplerConcurrencyTest {
    @Test
    void backgroundResizeWaitsForTheSharedExecutorMonitor() throws Exception {
        var field = LowResGrid.class.getDeclaredField("e");
        field.setAccessible(true);
        var executor = (ThreadPoolExecutor) field.get(null);
        int core = executor.getCorePoolSize();
        int maximum = executor.getMaximumPoolSize();
        try {
            assertResizeWaits(executor, () -> LowResGrid.setBackgroundThrottle(0));
        } finally {
            executor.setMaximumPoolSize(Math.max(maximum, executor.getCorePoolSize()));
            executor.setCorePoolSize(core);
            executor.setMaximumPoolSize(maximum);
        }
    }

    @Test
    void productionMixinResizeWaitsForTheSameExecutorMonitor() throws Exception {
        var field = StreamsSamplerConcurrencyMixin.class.getDeclaredField("e");
        field.setAccessible(true);
        Object previous = field.get(null);
        try (var executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                new java.util.concurrent.LinkedBlockingQueue<>())) {
            field.set(null, executor);
            try {
                assertResizeWaits(executor, StreamsSamplerConcurrencyTest::applyMixinLimit);
            } finally {
                field.set(null, previous);
            }
        }
    }

    @Test
    void overlappingShrinkAndGrowthCannotInstallMaximumBelowTheCurrentCoreSize() throws Exception {
        var field = StreamsSamplerConcurrencyMixin.class.getDeclaredField("e");
        field.setAccessible(true);
        Object previous = field.get(null);
        var adaptiveField = StreamsSamplerModeController.class.getDeclaredField("RUNTIME_ADAPTIVE_THREADS");
        adaptiveField.setAccessible(true);
        var adaptive = (AtomicInteger) adaptiveField.get(null);
        int previousAdaptive = adaptive.get();
        try (var executor = new PausingResizeExecutor();
             var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            field.set(null, executor);
            try {
                adaptive.set(1);
                assertEquals(1, StreamsSamplerModeController.threadPoolThreadLimit());
                var shrinking = workers.submit(StreamsSamplerConcurrencyTest::applyMixinLimit);
                assertTrue(executor.coreLowered.await(5, TimeUnit.SECONDS));

                adaptive.set(4);
                assertEquals(2, StreamsSamplerModeController.threadPoolThreadLimit(), "自适应建议受游玩期配置上限约束");
                var entered = new CountDownLatch(1);
                var growingThread = new AtomicReference<Thread>();
                var growing = workers.submit(() -> {
                    growingThread.set(Thread.currentThread());
                    entered.countDown();
                    applyMixinLimit();
                });
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!growing.isDone() && !waitingForExecutor(growingThread.get(), executor)
                        && System.nanoTime() < deadline) Thread.yield();
                assertTrue(growing.isDone() || waitingForExecutor(growingThread.get(), executor));

                executor.continueShrink.countDown();
                assertDoesNotThrow(() -> shrinking.get(5, TimeUnit.SECONDS),
                        "降容写入 max=1 之前，另一位调节者不能把 core 改成 2");
                growing.get(5, TimeUnit.SECONDS);
                assertEquals(2, executor.getCorePoolSize());
                assertEquals(2, executor.getMaximumPoolSize());
            } finally {
                executor.continueShrink.countDown();
                workers.shutdown();
                try {
                    assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
                } finally {
                    field.set(null, previous);
                    adaptive.set(previousAdaptive);
                }
            }
        }
    }

    private static void applyMixinLimit() {
        try {
            var method = StreamsSamplerConcurrencyMixin.class.getDeclaredMethod("plaincraft$applyDesiredSamplerLimit");
            method.setAccessible(true);
            method.invoke(null);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static final class PausingResizeExecutor extends ThreadPoolExecutor {
        final CountDownLatch coreLowered = new CountDownLatch(1);
        final CountDownLatch continueShrink = new CountDownLatch(1);
        private final AtomicBoolean paused = new AtomicBoolean();

        PausingResizeExecutor() {
            super(2, 2, 0, TimeUnit.MILLISECONDS, new java.util.concurrent.LinkedBlockingQueue<>());
        }

        @Override
        public void setCorePoolSize(int size) {
            super.setCorePoolSize(size);
            if (size != 1 || !paused.compareAndSet(false, true)) return;
            coreLowered.countDown();
            try {
                assertTrue(continueShrink.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new AssertionError(failure);
            }
        }
    }

    private static void assertResizeWaits(ThreadPoolExecutor executor, Runnable resize) throws Exception {
        var entered = new CountDownLatch(1);
        var finished = new CompletableFuture<Void>();
        var worker = new Thread(() -> {
            entered.countDown();
            try {
                resize.run();
                finished.complete(null);
            } catch (Throwable failure) {
                finished.completeExceptionally(failure);
            }
        }, "sampler-resize-regression");
        try {
            synchronized (executor) {
                worker.start();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!waitingForExecutor(worker, executor) && !finished.isDone()
                        && System.nanoTime() < deadline) Thread.yield();
                assertTrue(waitingForExecutor(worker, executor),
                        "读取和调整 core/max 必须共享执行器锁，避免交错写入非法容量");
                assertFalse(finished.isDone());
            }
            finished.get(5, TimeUnit.SECONDS);
        } finally {
            worker.join(5_000);
            assertFalse(worker.isAlive());
        }
    }

    private static boolean waitingForExecutor(Thread worker, ThreadPoolExecutor executor) {
        var waiting = ManagementFactory.getThreadMXBean().getThreadInfo(worker.threadId());
        return waiting != null && waiting.getThreadState() == Thread.State.BLOCKED
                && waiting.getLockInfo() != null
                && waiting.getLockInfo().getIdentityHashCode() == System.identityHashCode(executor);
    }

    @Test
    void samplerFactoryCreatesLowPriorityDaemonThreadsForEveryWorker() throws Exception {
        var field = LowResGrid.class.getDeclaredField("e");
        field.setAccessible(true);
        var executor = (ThreadPoolExecutor) field.get(null);
        var factory = executor.getThreadFactory();
        for (int worker = 0; worker < 3; worker++) {
            var observed = new CompletableFuture<Thread>();
            var thread = factory.newThread(() -> observed.complete(Thread.currentThread()));
            try {
                thread.start();
                var running = observed.get(5, TimeUnit.SECONDS);
                assertSame(thread, running);
                assertTrue(running.isDaemon());
                assertEquals(Thread.MIN_PRIORITY, running.getPriority());
                assertEquals("streamsreflowing-sampler", running.getName());
            } finally {
                thread.join(5_000);
                assertFalse(thread.isAlive());
            }
        }
    }

    @Test
    void poolResizeUsesPublicExecutorMethodsWithoutReflectingJdkWorkers() throws Exception {
        var node = new ClassNode();
        try (var stream = getClass().getResourceAsStream("StreamsSamplerConcurrencyMixin.class")) {
            assertNotNull(stream);
            new ClassReader(stream).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        boolean resizesPool = false;
        for (var method : node.methods) {
            for (var instruction : method.instructions) {
                if (!(instruction instanceof MethodInsnNode call)) continue;
                assertFalse(call.owner.startsWith("java/lang/reflect/"),
                        "调整并发数不能触发 JDK 私有反射或依赖 --add-opens");
                if (call.owner.equals("java/util/concurrent/ThreadPoolExecutor")
                        && call.name.equals("setMaximumPoolSize")) resizesPool = true;
            }
        }
        assertTrue(resizesPool, "仍须保留正式池容量调整");
    }
}
