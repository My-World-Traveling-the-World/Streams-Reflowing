package dev.streamsreflowing.compat.streamscontrol.gpu.bridge;

import org.lwjgl.opencl.CL10;

import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.IntSupplier;

/** 为 OpenCL 命令事件提供有时限的状态轮询。 */
final class OpenCLCommandWait {
    static final long DEFAULT_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(30L);

    private OpenCLCommandWait() {
    }

    static void await(IntSupplier statusQuery, long timeoutNanos) {
        awaitUntil(statusQuery, System.nanoTime() + timeoutNanos);
    }

    static void awaitUntil(IntSupplier statusQuery, long deadlineNanos) {
        while (true) {
            if (Thread.currentThread().isInterrupted()) {
                throw new CancellationException("OpenCL command wait interrupted");
            }

            int status = statusQuery.getAsInt();
            if (status == CL10.CL_COMPLETE) {
                return;
            }
            if (status < 0) {
                throw new IllegalStateException("OpenCL command failed with status " + status);
            }

            long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0L) {
                throw new IllegalStateException("OpenCL command timed out");
            }
            LockSupport.parkNanos(Math.min(250_000L, remainingNanos));
        }
    }
}
