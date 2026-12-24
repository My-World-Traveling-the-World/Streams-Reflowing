package dev.streamsreflowing.fabric.net;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongPredicate;

/** 每位玩家的水流网格送达记录，失败释放认领，最终缓存就绪后才记为已送达。 */
final class FlowGridDelivery {
    interface Access {
        byte[] cached();
        boolean incomplete();
        boolean current();
        void request(Runnable completion);
        void execute(Runnable delivery);
        void send(byte[] grid);
    }

    private final Set<Long> sent = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<Long, Object> pending = new ConcurrentHashMap<>();

    void request(long key, Access access) {
        if (sent.contains(key) || pending.containsKey(key)) return;
        byte[] cached = access.cached();
        if (cached != null && !access.incomplete()) {
            if (access.current() && sent.add(key) && cached.length > 0) access.send(cached);
            return;
        }
        Object claim = new Object();
        if (pending.putIfAbsent(key, claim) != null) return;
        try {
            access.request(() -> {
                try {
                    access.execute(() -> {
                        if (!pending.remove(key, claim) || !access.current()) return;
                        byte[] grid = access.cached();
                        if (grid == null || access.incomplete()) return;
                        if (sent.add(key) && grid.length > 0) access.send(grid);
                    });
                } catch (RuntimeException rejected) {
                    pending.remove(key, claim);
                }
            });
        } catch (RuntimeException rejected) {
            pending.remove(key, claim);
        }
    }

    void retain(LongPredicate keep) {
        sent.removeIf(key -> !keep.test(key));
        pending.keySet().removeIf(key -> !keep.test(key));
    }

    boolean delivered(long key) { return sent.contains(key); }
    int pendingCount() { return pending.size(); }
}
