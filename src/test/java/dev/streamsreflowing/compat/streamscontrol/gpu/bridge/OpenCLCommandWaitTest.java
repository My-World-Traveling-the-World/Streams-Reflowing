package dev.streamsreflowing.compat.streamscontrol.gpu.bridge;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class OpenCLCommandWaitTest {
    private static final int COMPLETE = 0;
    private static final int RUNNING = 1;

    @Test
    void pendingCommandTimesOutWithoutWaiting() {
        assertTrue(assertThrows(IllegalStateException.class,
                () -> OpenCLCommandWait.await(() -> RUNNING, 0L))
                .getMessage().contains("timed out"));
    }

    @Test
    void completedCommandReturnsBeforeTimeoutCheck() {
        AtomicInteger queries = new AtomicInteger();
        OpenCLCommandWait.await(() -> {
            queries.incrementAndGet();
            return COMPLETE;
        }, 0L);
        assertEquals(1, queries.get());
    }

    @Test
    void failedCommandReportsOpenClStatus() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> OpenCLCommandWait.await(() -> -5, 1_000_000_000L));
        assertTrue(failure.getMessage().contains("-5"));
    }

    @Test
    void interruptedWaitCancelsImmediately() {
        Thread.currentThread().interrupt();
        try {
            assertThrows(CancellationException.class,
                    () -> OpenCLCommandWait.await(() -> RUNNING, Long.MAX_VALUE));
        } finally {
            Thread.interrupted();
        }
    }
}
