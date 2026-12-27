package dev.streamsreflowing.core.river;

import dev.streamsreflowing.core.ColumnCache;
import dev.streamsreflowing.core.ColumnKey;
import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.grid.LowResGrid;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/** 单水位洪泛从已达水面试探出界通道，未贯通的列交还原队列复用。 */
final class SingleLevelSamples implements TerrainSampler {
    private static final int MAX_LINES = 12;
    private static final int MAX_STEPS = 8;
    private static final int MAX_BLOCKED = 256;
    private final TerrainSampler terrain;
    private final LongAdder requests = new LongAdder();
    private final LongAdder hits = new LongAdder();
    private ColumnCache known;
    private int waves;
    private int peakTargets;
    private boolean borderReached;
    private int probeRounds;
    private int nextProbe;
    private long firstClaim, queuedNanos, runNanos;
    private volatile boolean escaped;

    SingleLevelSamples(TerrainSampler terrain) {
        this.terrain = terrain;
    }

    @Override public double height(int x, int z) {
        if (known != null) {
            double value = known.get(ColumnKey.of(x, z), Double.NaN);
            if (!Double.isNaN(value)) {
                hits.increment();
                return value;
            }
        }
        requests.increment();
        return terrain.groundHeight(x, z);
    }

    // 只在建板线程、两轮采样之间写缓存，工作线程并行只读。
    void rememberBlocked(int x, int z, double ground) {
        if (!usable(ground)) return;
        if (known == null) known = new ColumnCache(32);
        if (known.size() < MAX_BLOCKED) known.put(ColumnKey.of(x, z), ground);
    }

    private static boolean usable(double ground) {
        return Double.isFinite(ground) && ground != RiverEngine.OCEAN_SKIP_HEIGHT
                && ground != RiverEngine.RIVER_SKIP_HEIGHT;
    }

    boolean leaks(List<Integer> frontier, int targets, boolean[] visited, FineLakeRefiner.Window window, int level) {
        waves++;
        peakTargets = Math.max(peakTargets, targets);
        // 湖岸可能绕过一段山脊才接近真正的出口。短洪泛只试一次，长洪泛隔一段再从新岸线取证。
        if (waves < nextProbe || probeRounds >= 3 || targets < 4) return false;
        // 小湖和狭窄出口按实际宽度分配试探线。每圈四个目标最多派出一条。
        int limit = Math.min(MAX_LINES, targets / 4);
        int left = window.width(), right = -1, top = window.height(), bottom = -1;
        for (int cell : frontier) {
            int col = cell % window.width(), row = cell / window.width();
            left = Math.min(left, col);
            right = Math.max(right, col);
            top = Math.min(top, row);
            bottom = Math.max(bottom, row);
        }
        // 从最外排垂直向外直走。第一步已访问的方向必定立即折返，给下一条岸线留出名额。
        var paths = new ArrayList<Path>(MAX_LINES);
        for (int cell : frontier) {
            int col = cell % window.width(), row = cell / window.width();
            if (col == left && !visited[cell - 1]) add(paths, limit, window, col, row, -1, 0);
            if (col == right && !visited[cell + 1]) add(paths, limit, window, col, row, 1, 0);
            if (row == top && !visited[cell - window.width()]) add(paths, limit, window, col, row, 0, -1);
            if (row == bottom && !visited[cell + window.width()]) add(paths, limit, window, col, row, 0, 1);
            if (paths.size() == limit) break;
        }
        if (paths.isEmpty()) return false;
        probeRounds++;
        nextProbe = waves + 3 * MAX_STEPS;
        LowResGrid.parallelForUneven(paths.size(), i -> paths.get(i).follow(visited, window, level), waves > MAX_STEPS);
        if (escaped) return true;
        // 工作线程各写自己的短路径，整批结束后归并，每轮至多另留 288 列。
        if (known == null) known = new ColumnCache(3 * MAX_STEPS * paths.size() * 2);
        for (Path path : paths) {
            for (int i = 0; i < path.size; i++) known.put(path.keys[i], path.heights[i]);
        }
        return false;
    }

    private void add(List<Path> paths, int limit, FineLakeRefiner.Window window, int col, int row, int dx, int dz) {
        if (paths.size() < limit && window.atBorder(col + MAX_STEPS * dx, row + MAX_STEPS * dz)) {
            paths.add(new Path(col, row, dx, dz));
        }
    }

    private final class Path {
        private final int col, row, dx, dz;
        private final long[] keys = new long[3 * MAX_STEPS];
        private final double[] heights = new double[3 * MAX_STEPS];
        private int size;

        Path(int col, int row, int dx, int dz) {
            this.col = col;
            this.row = row;
            this.dx = dx;
            this.dz = dz;
        }

        void follow(boolean[] visited, FineLakeRefiner.Window window, int level) {
            for (int step = 1; step <= MAX_STEPS; step++) {
                int nextCol = col + step * dx, nextRow = row + step * dz;
                if (visited[nextRow * window.width() + nextCol]) return;
                int x = window.minX() + 3 * nextCol, z = window.minZ() + 3 * nextRow;
                if (!wet(x, z, level) || !wet(x - 2 * dx, z - 2 * dz, level)
                        || !wet(x - dx, z - dz, level)) return;
                if (window.atBorder(nextCol, nextRow)) {
                    escaped = true;
                    return;
                }
            }
        }

        private boolean wet(int x, int z, int level) {
            // 任一路确认连续过水至边界即可拒绝整盆。其余线路在下一次取高前停下，仍等本批全部归还。
            if (escaped) return false;
            double ground = height(x, z);
            // 哨兵及异常高度交给常规洪泛判定，不作为提前拒绝的证据。
            if (!usable(ground)) return false;
            keys[size] = ColumnKey.of(x, z);
            heights[size++] = ground;
            return ground < level;
        }
    }

    void reachedBorder() { borderReached = true; }

    /** 组零由首个领工线程领取，整圈归并后再读计时。运行时间含等待最慢目标返回。 */
    void sampleWave(int groups, java.util.function.IntConsumer sample) {
        if (groups == 0) return;
        long submitted = System.nanoTime();
        LowResGrid.parallelForUneven(groups, group -> {
            if (group == 0) firstClaim = System.nanoTime();
            sample.accept(group);
        }, waves > MAX_STEPS);
        queuedNanos += firstClaim - submitted;
        runNanos += System.nanoTime() - firstClaim;
    }

    void report(LakeLevelTrials.Counts counts) {
        counts.waveQueueNanos += queuedNanos;
        counts.waveRunNanos += runNanos;
        counts.waves += waves;
        counts.peakTargets = Math.max(counts.peakTargets, peakTargets);
        if (borderReached) counts.borderLeaks++;
        counts.singleFloods++;
        counts.groundRequests += requests.sum();
        counts.reusedColumns += hits.sum();
        if (probeRounds != 0) counts.leakChecks++;
        counts.probeRounds += probeRounds;
        if (escaped) counts.earlyLeaks++;
    }
}
