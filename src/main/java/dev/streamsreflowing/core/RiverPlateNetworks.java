package dev.streamsreflowing.core;

import com.google.common.collect.MapMaker;
import dev.streamsreflowing.Constants;
import dev.streamsreflowing.compat.streamscontrol.StreamsSamplerModeController;
import dev.streamsreflowing.core.cache.NetworkStore;
import dev.streamsreflowing.core.cache.PlateRiverCache;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.plate.PlateSource;
import dev.streamsreflowing.core.river.RiverNetwork;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** 两层板块缓存：连接网可以读取基础板，基础板不会反过来等待连接网。 */
final class RiverPlateNetworks implements AutoCloseable {
    private final PlateRiverCache base = new PlateRiverCache(StreamsSamplerModeController::desiredPlateCacheCapacity);
    private final PlateRiverCache connected = new PlateRiverCache(StreamsSamplerModeController::desiredPlateCacheCapacity);
    private final boolean connect;
    private final BiFunction<PlateKey, Request, RiverNetwork> buildBase;
    private final BiFunction<PlateKey, Function<PlateKey, RiverNetwork>, RiverNetwork> buildConnected;
    // 线程退出时允许释放最后一次查询的河网。仍在运行的线程由 ThreadLocal 持有，关服时统一摘除。
    private final Set<Memo> memos = Collections.newSetFromMap(new MapMaker().weakKeys().makeMap());
    private final ThreadLocal<Memo> local = ThreadLocal.withInitial(() -> {
        Memo memo = new Memo();
        memos.add(memo);
        return memo;
    });
    private volatile NetworkStore store;
    private volatile boolean closed;

    /** 整组引用在关服时摘除，避免并发地清掉命中的 value、却留下 key。 */
    private static final class Memo {
        volatile Object[] slots = new Object[18];
        boolean publishedOnly;
    }

    /** 足迹外沿和湖口回查可能跨过最初枚举的板，或刚好在查询途中被淘汰。缺证时保留建筑。 */
    boolean testPublished(BooleanSupplier test) {
        var memo = openMemo();
        boolean previous = memo.publishedOnly;
        memo.publishedOnly = true;
        try {
            return test.getAsBoolean();
        } catch (MissingPlate missing) {
            return false;
        } finally {
            memo.publishedOnly = previous;
        }
    }

    private static final class MissingPlate extends RuntimeException {
        MissingPlate() { super(null, null, false, false); }
    }

    private static RiverNetwork published(RiverNetwork network) {
        if (network == null) throw new MissingPlate();
        return network;
    }

    /** 一次认领携带自己的来源。连接网补建基础邻板时仍能看到上层请求的目标。 */
    static final class Request {
        final PlateKey target;
        final PlateSource source;
        final String caller = Thread.currentThread().getName();
        private PlateSource.Result result = PlateSource.Result.SHARED;

        private Request(PlateKey target, PlateSource source) {
            this.target = target;
            this.source = source;
        }
    }

    RiverPlateNetworks(boolean connect, BiFunction<PlateKey, Request, RiverNetwork> buildBase,
                       BiFunction<PlateKey, Function<PlateKey, RiverNetwork>, RiverNetwork> buildConnected) {
        this.connect = connect;
        this.buildBase = buildBase;
        this.buildConnected = buildConnected;
    }

    void setStore(NetworkStore store) {
        this.store = store;
    }

    void setStartupCenter(PlateKey center) {
        base.setStartupCenter(center);
        if (connect) connected.setStartupCenter(center);
    }

    RiverNetwork baseFor(PlateKey key) {
        return baseFor(key, null);
    }

    private RiverNetwork baseFor(PlateKey key, Request request) {
        Memo localMemo = openMemo();
        if (localMemo.publishedOnly) return published(peekBase(key));
        Object[] slots = localMemo.slots;
        if (slots == null) throw closedFailure();
        if (key.equals(slots[16])) {
            var memo = (RiverNetwork) slots[17];
            if (request == null || connect || sharePreparedMemo(base, key, memo)) return memo;
        }
        RiverNetwork network = base.get(key, () -> loadOrBuildBase(key, owner(key, request)),
                () -> buildBase.apply(key, new Request(key, PlateSource.TIMEOUT_FALLBACK)));
        slots[16] = key;
        slots[17] = network;
        return network;
    }

    RiverNetwork networkFor(PlateKey key) {
        return networkFor(key, null);
    }

    PlateSource.Result prepare(PlateKey key, PlateSource source) {
        var request = new Request(key, source);
        networkFor(key, request);
        return request.result;
    }

    private RiverNetwork networkFor(PlateKey key, Request request) {
        if (!connect) return baseFor(key, request);
        Memo localMemo = openMemo();
        if (localMemo.publishedOnly) return published(peek(key));
        Object[] slots = localMemo.slots;
        if (slots == null) throw closedFailure();
        int index = (key.hashCode() * 0x9E3779B1 >>> 29) << 1;
        if (key.equals(slots[index])) {
            var memo = (RiverNetwork) slots[index + 1];
            if (request == null || sharePreparedMemo(connected, key, memo)) return memo;
        }
        RiverNetwork network = connected.get(key, () -> connect(key, owner(key, request)),
                () -> connect(key, new Request(key, PlateSource.TIMEOUT_FALLBACK)));
        slots[index] = key;
        slots[index + 1] = network;
        return network;
    }

    /** 预热必须把目标板交给共享缓存。若已有构建者，回到 get 等待它发布。 */
    private static boolean sharePreparedMemo(PlateRiverCache cache, PlateKey key, RiverNetwork memo) {
        return cache.isReady(key) || cache.restoreIfIdle(key, memo);
    }

    /** 异步认领后直接构建；再调 networkFor 会等待自己的认领。 */
    CompletableFuture<Void> request(PlateKey key, Executor executor, PlateSource source) {
        if (closed) return CompletableFuture.failedFuture(closedFailure());
        var request = new Request(key, source);
        return activeCache().request(key, executor, () -> connect ? connect(key, request) : loadOrBuildBase(key, request));
    }

    /** 热路径不分配请求对象；普通列查询只在缓存认领成功后补充来源。 */
    private static Request owner(PlateKey key, Request request) {
        return request == null ? new Request(key, PlateSource.DIRECT) : request;
    }

    private RiverNetwork connect(PlateKey key, Request request) {
        request.result = PlateSource.Result.BUILT;
        return buildConnected.apply(key, neighbor -> baseFor(neighbor, request));
    }

    private RiverNetwork loadOrBuildBase(PlateKey key, Request request) {
        NetworkStore disk = store;
        RiverNetwork stored = disk == null ? null : disk.load(key);
        if (!connect) request.result = stored == null ? PlateSource.Result.BUILT : PlateSource.Result.RESTORED;
        if (stored != null) return stored;
        RiverNetwork network = buildBase.apply(key, request);
        if (disk != null && !closed) disk.save(key, network);
        return network;
    }

    boolean contains(PlateKey key) { return activeCache().contains(key); }
    CompletableFuture<Void> completionIfClaimed(PlateKey key) { return activeCache().completionIfClaimed(key); }
    /** 复制不可变河网引用后再采样，避免检查就绪后被容量淘汰而隐式重建。 */
    RiverNetwork peek(PlateKey key) { return closed?null:activeCache().peek(key); }
    RiverNetwork peekBase(PlateKey key) { return closed?null:base.peek(key); }
    boolean isReady(PlateKey key) { return activeCache().isReady(key); }
    int cachedBaseCount() { return base.size(); }
    long estimatedHeapBytes() { return base.estimatedHeapBytes() + connected.estimatedHeapBytes(); }
    boolean isClosed() { return closed; }

    private PlateRiverCache activeCache() { return connect ? connected : base; }

    int cacheState(PlateKey key) {
        if (isReady(key)) return RiverEngine.PLATE_READY;
        NetworkStore disk = store;
        if (closed || connect || disk == null || base.contains(key)) return RiverEngine.PLATE_MISSING;
        RiverNetwork restored;
        try {
            restored = disk.load(key);
        } catch (RuntimeException failure) {
            Constants.LOG.warn("[SR-PLATE-RESTORE] 河流板块 {} 读取失败，将重新构建", key, failure);
            return RiverEngine.PLATE_MISSING;
        }
        if (restored == null) return RiverEngine.PLATE_MISSING;
        return base.restoreIfIdle(key, restored) ? RiverEngine.PLATE_RESTORED : RiverEngine.PLATE_MISSING;
    }

    private Memo openMemo() {
        if (closed) throw closedFailure();
        Memo memo = local.get();
        if (closed) {
            // 允许线程恰好在关闭后完成 ThreadLocal 初始化，但不能再保留它的表。
            memo.slots = null;
            memos.remove(memo);
            throw closedFailure();
        }
        return memo;
    }

    @Override public void close() {
        closed = true;
        connected.close();
        base.close();
        for (Memo memo : memos) memo.slots = null;
        memos.clear();
    }

    private static CancellationException closedFailure() {
        return new CancellationException("河流世界已关闭");
    }
}
