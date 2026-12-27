package dev.streamsreflowing.core.river;

import dev.streamsreflowing.core.ColumnCache;
import dev.streamsreflowing.core.ColumnKey;
import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.grid.LowResGrid;
import dev.streamsreflowing.core.plate.PlateDomain;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import java.util.List;

/** 一次盆地重识别内的多水位试算。池形可移动，取高始终以世界坐标为键。 */
final class LakeLevelTrials {
    private final TerrainSampler source;
    private final LowResGrid grid;
    private final PlateDomain domain;
    private final double margin;
    private final TouchedCellMask scratch;
    private final long[] timings;
    private final Counts counts;
    private final Stripe[] stripes = new Stripe[16];
    private final DoubleArrayList wetHeights = new DoubleArrayList();
    private List<Integer> previousPool;
    private Lake previousLake;

    LakeLevelTrials(TerrainSampler source, LowResGrid grid, PlateDomain domain, double margin,
                    TouchedCellMask scratch, long[] timings, Counts counts) {
        this.source = source;
        this.grid = grid;
        this.domain = domain;
        this.margin = margin;
        this.scratch = scratch;
        this.timings = timings;
        this.counts = counts;
        for (int i = 0; i < stripes.length; i++) stripes[i] = new Stripe();
    }

    Lake refine(List<Integer> pool, int level, double[] stats) {
        counts.trials++;
        if (canReuseShape(pool, level)) {
            counts.reusedShapes++;
            // 逐项重算水深，避免用差值乘面积改变浮点累加顺序。
            for (int i = 0; i < wetHeights.size(); i++) {
                stats[0] += level - wetHeights.getDouble(i);
                stats[1]++;
            }
            if (previousLake == null) return null;
            return new Lake(level, previousLake.digDepth(), previousLake.spacing(),
                    previousLake.cellMinX(), previousLake.cellMinZ(), previousLake.cellsWide(),
                    previousLake.cellsHigh(), previousLake.mask());
        }
        previousPool = null;
        wetHeights.clear();
        for (Stripe stripe : stripes) stripe.beginTrial();
        Lake lake = FineLakeRefiner.refine(pool, level, (x, z) -> sample(x, z, level),
                grid, domain, margin, stats, scratch, timings, wetHeights);
        for (Stripe stripe : stripes) {
            counts.reusedColumns += stripe.hits;
            counts.groundRequests += stripe.requests;
        }
        previousPool = List.copyOf(pool);
        previousLake = lake;
        return lake;
    }

    private boolean canReuseShape(List<Integer> pool, int level) {
        if (previousPool == null || !previousPool.equals(pool)) return false;
        // 起点、内部、四邻目标及各个来向的中间脊都按同一水位比较。全部干湿判断相同，
        // 队列、出界和预算判定才会相同；有一列翻转就重新洪泛，仍可复用原始地形。
        for (Stripe stripe : stripes) {
            if (level <= stripe.highestWet || level > stripe.lowestDry) return false;
        }
        return true;
    }

    private double sample(int x, int z, int level) {
        long key = ColumnKey.of(x, z);
        Stripe stripe = stripes[(int) (key >>> 60)];
        synchronized (stripe) {
            double known = stripe.heights.get(key, Double.NaN);
            if (!Double.isNaN(known)) {
                stripe.hits++;
                stripe.observe(known, level);
                return known;
            }
            stripe.requests++;
        }
        // 精采在锁外并行。重识别使用 groundHeightExact，不能混入此处的 groundHeight。
        double ground = source.groundHeight(x, z);
        synchronized (stripe) {
            if (!Double.isFinite(ground) || ground == RiverEngine.OCEAN_SKIP_HEIGHT
                    || ground == RiverEngine.RIVER_SKIP_HEIGHT) {
                stripe.highestWet = Double.POSITIVE_INFINITY;
            } else {
                stripe.observe(ground, level);
                // 每盆最多保留 65536 列。超出后仍记入本轮干湿边界，下一轮按需重取。
                if (stripe.heights.size() < 4096) stripe.heights.put(key, ground);
            }
        }
        return ground;
    }

    private static final class Stripe {
        final ColumnCache heights = new ColumnCache(32);
        double highestWet, lowestDry;
        int hits, requests;

        void beginTrial() {
            highestWet = Double.NEGATIVE_INFINITY;
            lowestDry = Double.POSITIVE_INFINITY;
            hits = requests = 0;
        }

        void observe(double height, int level) {
            if (height < level) highestWet = Math.max(highestWet, height);
            else lowestDry = Math.min(lowestDry, height);
        }
    }

    /** 由建板线程在每轮采样结束后归并。向地形采样器发出的请求仍可能命中其共享缓存。 */
    static final class Counts {
        long fullWindowColumns, exactRequests;
        long trials, reusedShapes, reusedColumns, groundRequests;
        long singleFloods, leakChecks, earlyLeaks, waves, peakTargets, borderLeaks, probeRounds;
        long waveQueueNanos, waveRunNanos;
    }
}
