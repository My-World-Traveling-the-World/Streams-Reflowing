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
    private static final int STEPS_PER_ROUND = MAX_LINES * MAX_STEPS;
    private static final int BASE_ROUNDS = 3;
    private static final int WIDE_FRONT = 32;
    private static final int MAX_BLOCKED = 256;
    private final TerrainSampler terrain;
    private final LongAdder requests = new LongAdder();
    private final LongAdder hits = new LongAdder();
    private ColumnCache known;
    private int waves;
    private int peakTargets;
    private boolean borderReached;
    private int probeRounds;
    private int remainingSteps = BASE_ROUNDS * STEPS_PER_ROUND;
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
        if (waves < nextProbe || targets < 4) return false;
        boolean wide = waves > MAX_STEPS && targets >= WIDE_FRONT;
        // 宽岸遇脊早停后可把剩余步数留给后续水面。每批按整条路径预留，合并后只扣实际尝试的步数。
        if (!wide && probeRounds >= BASE_ROUNDS) return false;
        int steps = wide ? MAX_STEPS * 2 : MAX_STEPS;
        int limit = Math.min(Math.min(remainingSteps, STEPS_PER_ROUND) / steps, targets / 4);
        if (limit == 0) return false;
        int left = window.width(), right = -1, top = window.height(), bottom = -1;
        for (int cell : frontier) {
            int col = cell % window.width(), row = cell / window.width();
            left = Math.min(left, col);
            right = Math.max(right, col);
            top = Math.min(top, row);
            bottom = Math.max(bottom, row);
        }
        // 宽岸突出的干堤旁可能有退后一格的水道。每个方向仍先选一条，窄岸保留原岸序。
        int inset = wide ? 1 : 0;
        var probes = new Probes(limit, steps, window);
        for (int cell : frontier) {
            int col = cell % window.width(), row = cell / window.width();
            if (col <= left + inset && !visited[cell - 1]) probes.offer(col, row, -1, 0);
            if (col >= right - inset && !visited[cell + 1]) probes.offer(col, row, 1, 0);
            if (row <= top + inset && !visited[cell - window.width()]) probes.offer(col, row, 0, -1);
            if (row >= bottom - inset && !visited[cell + window.width()]) probes.offer(col, row, 0, 1);
            if (probes.full()) break;
        }
        var paths = probes.paths;
        if (paths.isEmpty()) return false;
        probeRounds++;
        nextProbe = waves + (wide ? MAX_STEPS : 3 * MAX_STEPS);
        LowResGrid.parallelForUneven(paths.size(), i -> paths.get(i).follow(visited, window, level), waves > MAX_STEPS);
        if (!escaped && !wide && limit == 1 && frontier.size() > 1) {
            retryNarrowOutlet(paths, frontier, visited, window, level);
        }
        if (escaped) return true;
        // 工作线程各写自己的短路径，整批结束后归并，每轮至多另留 288 列。
        if (known == null) known = new ColumnCache(3 * steps * paths.size() * 2);
        for (Path path : paths) {
            remainingSteps -= path.attempted;
            for (int i = 0; i < path.size; i++) known.put(path.keys[i], path.heights[i]);
        }
        return false;
    }

    /** 窄口只有一条试探线。首排被干堤挡住时，同侧并排的水道可接着用本轮剩余步数。 */
    private void retryNarrowOutlet(List<Path> paths, List<Integer> frontier, boolean[] visited,
                                   FineLakeRefiner.Window window, int level) {
        Path first = paths.getFirst();
        int left = first.steps - first.attempted;
        for (int cell : frontier) {
            if (left == 0 || escaped) break;
            int col = cell % window.width(), row = cell / window.width();
            if (col == first.col && row == first.row) continue;
            if (first.dx == 0 ? row != first.row : col != first.col) continue;
            if (visited[cell + first.dx + first.dz * window.width()]) continue;
            if (!window.atBorder(col + left * first.dx, row + left * first.dz)) continue;
            var path = new Path(col, row, first.dx, first.dz, left);
            path.follow(visited, window, level);
            paths.add(path);
            left -= path.attempted;
        }
    }

    private final class Probes {
        final List<Path> paths = new ArrayList<>(MAX_LINES);
        private final int limit, steps;
        private final FineLakeRefiner.Window window;
        private int unique;

        Probes(int limit, int steps, FineLakeRefiner.Window window) {
            this.limit = limit;
            this.steps = steps;
            this.window = window;
        }

        boolean full() {
            return paths.size() == limit && unique == Math.min(limit, 4);
        }

        void offer(int col, int row, int dx, int dz) {
            if (full() || !window.atBorder(col + steps * dx, row + steps * dz)) return;
            for (int i = 0; i < unique; i++) {
                Path path = paths.get(i);
                if (path.dx == dx && path.dz == dz) {
                    if (paths.size() < limit) paths.add(new Path(col, row, dx, dz, steps));
                    return;
                }
            }
            if (paths.size() == limit) paths.removeLast();
            paths.add(unique++, new Path(col, row, dx, dz, steps));
        }
    }

    private final class Path {
        private final int col, row, dx, dz, steps;
        private final long[] keys;
        private final double[] heights;
        private int size;
        private int attempted;

        Path(int col, int row, int dx, int dz, int steps) {
            this.col = col;
            this.row = row;
            this.dx = dx;
            this.dz = dz;
            this.steps = steps;
            this.keys = new long[3 * steps];
            this.heights = new double[3 * steps];
        }

        void follow(boolean[] visited, FineLakeRefiner.Window window, int level) {
            for (int step = 1; step <= steps; step++) {
                int nextCol = col + step * dx, nextRow = row + step * dz;
                if (visited[nextRow * window.width() + nextCol]) return;
                attempted = step;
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
        // 每个湖盆从第一圈就有串行依赖。开局在现有池内有限提前，避免每个新盆再排八次长队。
        LowResGrid.parallelForUneven(groups, group -> {
            if (group == 0) firstClaim = System.nanoTime();
            sample.accept(group);
        }, true);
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
