package dev.streamsreflowing.fabric.mixin;

import dev.streamsreflowing.core.grid.LowResGrid;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import static org.junit.jupiter.api.Assertions.*;

/** 线程优先级由实际线程工厂保证，调整并发数无需访问 JDK 私有线程集合。 */
class StreamsSamplerConcurrencyTest {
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
