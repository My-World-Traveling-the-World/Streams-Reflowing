package dev.streamsreflowing.core.terrain;

import dev.streamsreflowing.core.ColumnKey;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.LongAdder;

/** 按查询语义缓存列高；显式等价的接口共享结果和在途计算，其余接口独立。 */
public final class CachingTerrainSampler implements TerrainSampler {
    private final TerrainSampler delegate;
    private final ColumnCache heights;
    private final ColumnQuery gridQuery;
    private final ColumnCache surfaces;
    private final ColumnCache grounds;
    private final ColumnCache exactGrounds;
    private final LongAdder hits = new LongAdder();
    private final LongAdder misses = new LongAdder();
    private final LongAdder computations = new LongAdder();
    private final LongAdder sharedWaits = new LongAdder();
    private final LongAdder computeNanos = new LongAdder();
    private final LongAdder waitNanos = new LongAdder();

    public CachingTerrainSampler(TerrainSampler delegate, int capacity) {
        this(delegate, capacity, Double.NaN);
    }

    public CachingTerrainSampler(TerrainSampler delegate, int capacity, double uncachedHeight) {
        this.delegate = Objects.requireNonNull(delegate);
        heights = new ColumnCache(capacity, uncachedHeight, delegate::height);
        gridQuery = delegate::sampleGridHeight;
        // 地表查询沿用原有契约，允许缓存其他查询不保留的海洋哨兵。
        surfaces = new ColumnCache(capacity, Double.NaN, delegate::surfaceHeight);
        var sharing = delegate.heightQuerySharing();
        grounds = sharing == HeightQuerySharing.HEIGHT_GROUND || sharing == HeightQuerySharing.ALL_GROUND
                ? heights : new ColumnCache(capacity, uncachedHeight, delegate::groundHeight);
        exactGrounds = switch (sharing) {
            case HEIGHT_EXACT, ALL_GROUND -> heights;
            case GROUND_EXACT -> grounds;
            default -> new ColumnCache(capacity, uncachedHeight, delegate::groundHeightExact);
        };
    }

    @Override public TerrainSampler gridHeightSource() { return delegate.gridHeightSource(); }
    @Override public double height(int x, int z) { return heights.get(x, z); }
    @Override public double knownGridHeight(int x, int z) {
        Double cached = heights.values.get(ColumnKey.of(x, z));
        if (cached == null) return delegate.knownGridHeight(x, z);
        // 真正的 NaN 仍交给常规缓存读取，只在最终返回结果时记一次命中。
        if (!cached.isNaN()) hits.increment();
        return cached;
    }

    @Override public double sampleGridHeight(int x, int z) {
        // 预查和执行之间可能已经有邻板完成，仍走同一份缓存与在途认领。
        return heights.get(x, z, gridQuery);
    }

    @Override public double surfaceHeight(int x, int z) { return surfaces.get(x, z); }
    @Override public double groundHeight(int x, int z) { return grounds.get(x, z); }
    @Override public double groundHeightExact(int x, int z) { return exactGrounds.get(x, z); }
    @Override public HeightQuerySharing heightQuerySharing() { return delegate.heightQuerySharing(); }
    @Override public int waterBiomeClass(int x, int z) { return delegate.waterBiomeClass(x, z); }
    @Override public int waterBiomeClassAt(int x, int y, int z) { return delegate.waterBiomeClassAt(x, y, z); }
    @Override public double riverSurface(int x, int z) { return delegate.riverSurface(x, z); }
    @Override public boolean outletBiomeOk(int x, int y, int z) { return delegate.outletBiomeOk(x, y, z); }
    @Override public boolean hasEstimate() { return delegate.hasEstimate(); }
    @Override public boolean useHybridGridFill() { return delegate.useHybridGridFill(); }
    @Override public double estimate(int x, int z) { return delegate.estimate(x, z); }
    @Override public boolean openAt(int x, int y, int z) { return delegate.openAt(x, y, z); }
    @Override public boolean bakedCalibration() { return delegate.bakedCalibration(); }

    /** 命中已完成缓存的次数，不包含等待中的请求或已实际执行的计算。 */
    public long hits() { return hits.sum(); }
    public long misses() { return misses.sum(); }

    public int hitPercent() {
        long cached = hits();
        long total = cached + misses();
        return total > 0L ? (int) (cached * 100L / total) : 0;
    }

    /** 按实际缓存槽汇总命中、计算和等待，等价查询也只计一次底层计算。 */
    public Stats stats() {
        return new Stats(hits(), misses(), computations.sum(), sharedWaits.sum(),
                computeNanos.sum(), waitNanos.sum());
    }

    public record Stats(long cacheHits, long cacheMisses, long computations, long sharedWaits,
                        long computeNanos, long waitNanos) { }

    @FunctionalInterface
    private interface ColumnQuery {
        double sample(int x, int z);
    }

    /** 容量只限制已完成结果；在途条目在成功、哨兵返回或异常后均移除。 */
    private final class ColumnCache {
        private final int capacity;
        private final double uncachedHeight;
        private final ColumnQuery query;
        private final ConcurrentHashMap<Long, Double> values = new ConcurrentHashMap<>();
        private final ConcurrentLinkedQueue<Long> insertionOrder = new ConcurrentLinkedQueue<>();
        private final ConcurrentHashMap<Long, CompletableFuture<Double>> pending = new ConcurrentHashMap<>();

        private ColumnCache(int capacity, double uncachedHeight, ColumnQuery query) {
            this.capacity = Math.max(0, capacity);
            this.uncachedHeight = uncachedHeight;
            this.query = query;
        }

        double get(int x, int z) {
            return get(x, z, query);
        }

        double get(int x, int z, ColumnQuery source) {
            long key = ColumnKey.of(x, z);
            Double cached = values.get(key);
            if (cached != null) {
                hits.increment();
                return cached;
            }
            var result = new CompletableFuture<Double>();
            var existing = pending.putIfAbsent(key, result);
            if (existing != null) return await(existing);
            try {
                // 首次查表与认领之间，上一位计算者可能已完成并撤下在途条目。
                cached = values.get(key);
                if (cached != null) {
                    hits.increment();
                    result.complete(cached);
                    return cached;
                }
                long started = System.nanoTime();
                computations.increment();
                double sampled;
                try {
                    sampled = source.sample(x, z);
                } finally {
                    computeNanos.add(System.nanoTime() - started);
                }
                if (sampled != uncachedHeight) {
                    values.put(key, sampled);
                    misses.increment();
                    insertionOrder.offer(key);
                    Long oldest;
                    while (values.size() > capacity && (oldest = insertionOrder.poll()) != null) {
                        values.remove(oldest);
                    }
                }
                result.complete(sampled);
                return sampled;
            } catch (RuntimeException | Error failure) {
                result.completeExceptionally(failure);
                throw failure;
            } finally {
                pending.remove(key, result);
            }
        }

        private double await(CompletableFuture<Double> result) {
            sharedWaits.increment();
            long started = System.nanoTime();
            try {
                return result.join();
            } catch (CompletionException failure) {
                if (failure.getCause() instanceof RuntimeException cause) throw cause;
                if (failure.getCause() instanceof Error cause) throw cause;
                throw failure;
            } finally {
                waitNanos.add(System.nanoTime() - started);
            }
        }
    }
}
