package dev.streamsreflowing.fabric.net;

import java.util.ArrayDeque;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 使用生产送达入口，反复扫描只登记一个请求，最终缓存就绪后记录 sent。 */
class FlowGridDeliveryTest {
    private static final class Access implements FlowGridDelivery.Access {
        final ArrayDeque<Runnable> callbacks = new ArrayDeque<>();
        final ArrayDeque<Runnable> server = new ArrayDeque<>();
        byte[] grid;
        boolean incomplete;
        boolean current = true;
        boolean reject;
        int requests;
        int packets;
        @Override public byte[] cached() { return grid; }
        @Override public boolean incomplete() { return incomplete; }
        @Override public boolean current() { return current; }
        @Override public void request(Runnable completion) { requests++; callbacks.add(completion); }
        @Override public void execute(Runnable delivery) {
            if (reject) throw new RejectedExecutionException();
            server.add(delivery);
        }
        @Override public void send(byte[] value) { assertSame(grid, value); packets++; }
        void complete() { callbacks.remove().run(); server.remove().run(); }
    }

    @Test void repeatedScanWhileBuildingUsesOneCallbackAndOneServerDelivery() {
        var state = new FlowGridDelivery();
        var access = new Access();
        for (int scan = 0; scan < 20; scan++) state.request(3, access);
        assertEquals(1, access.requests);
        assertEquals(1, state.pendingCount());
        access.grid = new byte[]{1};
        access.complete();
        for (int scan = 0; scan < 20; scan++) state.request(3, access);
        assertTrue(state.delivered(3));
        assertEquals(1, access.packets);
        assertEquals(1, access.requests);
        assertEquals(0, state.pendingCount());
    }

    @Test void readyCacheOnNextScanIsMarkedSentWithoutEnqueueing() {
        var state = new FlowGridDelivery();
        var access = new Access();
        access.grid = new byte[]{1};
        state.request(7, access);
        state.request(7, access);
        assertTrue(state.delivered(7));
        assertEquals(1, access.packets);
        assertEquals(0, access.requests);
    }

    @Test void incompleteAndEmptyGridsHaveDifferentDeliverySemantics() {
        var state = new FlowGridDelivery();
        var access = new Access();
        access.grid = new byte[0];
        access.incomplete = true;
        state.request(7, access);
        assertFalse(state.delivered(7));
        assertEquals(1, access.requests);
        access.incomplete = false;
        access.complete();
        assertTrue(state.delivered(7), "最终空网格也应结束重复扫描");
        assertEquals(0, access.packets);
    }

    @Test void failedBuildCanRetryWithoutPlayerMovement() {
        var state = new FlowGridDelivery();
        var access = new Access();
        state.request(3, access);
        access.complete();
        assertFalse(state.delivered(3));
        assertEquals(0, state.pendingCount());
        state.request(3, access);
        access.grid = new byte[]{2};
        access.complete();
        assertEquals(2, access.requests);
        assertEquals(1, access.packets);
    }

    @Test void rejectedServerDeliveryReleasesPendingAndWorldReplacementDoesNotSend() {
        var state = new FlowGridDelivery();
        var access = new Access();
        state.request(3, access);
        access.reject = true;
        access.callbacks.remove().run();
        assertEquals(0, state.pendingCount());
        access.reject = false;
        state.request(3, access);
        access.grid = new byte[]{2};
        access.current = false;
        access.complete();
        assertFalse(state.delivered(3));
        assertEquals(0, access.packets);
    }

    @Test void lateCompletionCannotConsumeAClaimAfterLeavingAndReturning() {
        var state = new FlowGridDelivery();
        var access = new Access();
        state.request(3, access);
        state.retain(key -> false);
        state.request(3, access);
        access.grid = new byte[]{2};
        access.complete();
        assertEquals(1, state.pendingCount());
        assertFalse(state.delivered(3));
        access.complete();
        assertEquals(0, state.pendingCount());
        assertEquals(1, access.packets);
    }
}
