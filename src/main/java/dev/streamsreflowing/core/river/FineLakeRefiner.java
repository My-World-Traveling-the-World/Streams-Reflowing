package dev.streamsreflowing.core.river;

import dev.streamsreflowing.Constants;
import dev.streamsreflowing.core.grid.LowResGrid;
import dev.streamsreflowing.core.plate.PlateDomain;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 细湖洪泛阶段单独拥有采样与边界判定；保留原迭代顺序以免改变湖形。 */
final class FineLakeRefiner {
    private static boolean isInterior(LowResGrid lowResGrid, boolean[] blArray, int n, int n2) {
        if (n == n2) {
            return true;
        }
        int n4 = lowResGrid.gi(n);
        int n5 = lowResGrid.gj(n);
        for (int i = -2; i <= 2; ++i) {
            for (int j = -2; j <= 2; ++j) {
                if (j == 0 && i == 0 || lowResGrid.valid(n4 + j, n5 + i) && blArray[lowResGrid.idx(n4 + j, n5 + i)]) continue;
                return false;
            }
        }
        return true;
    }

    static Lake refine(List<Integer> list, int n4, TerrainSampler terrainSampler, LowResGrid lowResGrid, PlateDomain plateDomain, double d, double[] dArray, TouchedCellMask scratch, long[] timings) {
        return refine(list, n4, terrainSampler, lowResGrid, plateDomain, d, dArray, scratch, timings, null);
    }

    /** 单水位只在成湖时使用水深。多水位还要重放失败统计，仍走完整的原序洪泛。 */
    static Lake refineSingleLevel(List<Integer> cells, int level, TerrainSampler terrain, LowResGrid grid,
                                  PlateDomain domain, double margin, double[] stats, TouchedCellMask scratch,
                                  long[] timings, LakeLevelTrials.Counts counts) {
        var samples = new SingleLevelSamples(terrain);
        Lake lake = refine(cells, level, samples, grid, domain, margin, stats, scratch, timings);
        samples.report(counts);
        return lake;
    }

    static Lake refine(List<Integer> list, int n4, TerrainSampler terrainSampler, LowResGrid lowResGrid,
                       PlateDomain plateDomain, double d, double[] dArray, TouchedCellMask scratch,
                       long[] timings, DoubleArrayList wetHeights) {
        TouchedCellMask owned = scratch != null ? scratch : new TouchedCellMask(lowResGrid.size());
        // 所有提前拒绝与采样异常都走归还，不能让下一候选继承旧成员关系。
        try (var lease = owned.prepare(list)) {
            return refineMarked(list, n4, terrainSampler, lowResGrid, plateDomain, d, dArray, lease.cells(), timings, wetHeights);
        }
    }

    private static Lake refineMarked(List<Integer> list, int n4, TerrainSampler terrainSampler, LowResGrid lowResGrid,
                                     PlateDomain plateDomain, double d, double[] dArray, boolean[] blArray,
                                     long[] timings, DoubleArrayList wetHeights) {
        int n5;
        int n6;
        int n7;
        int n8;
        int n9;
        int n10;
        int n11;
        int n12;
        int n13;
        int n142;
        int n16 = 3 * lowResGrid.spacing;
        int n17 = lowResGrid.spacing >> 1;
        int n18 = Integer.MAX_VALUE;
        int n19 = Integer.MAX_VALUE;
        int n20 = Integer.MIN_VALUE;
        int n21 = Integer.MIN_VALUE;
        for (int n144 : list) {
            n13 = lowResGrid.worldX(lowResGrid.gi(n144));
            n12 = lowResGrid.worldZ(lowResGrid.gj(n144));
            n18 = Math.min(n18, n13);
            n20 = Math.max(n20, n13);
            n19 = Math.min(n19, n12);
            n21 = Math.max(n21, n12);
        }
        int n22 = n18 - n17 - n16;
        n142 = n19 - n17 - n16;
        n13 = (n20 + n17 + n16 - n22) / 3 + 1;
        n12 = (n21 + n17 + n16 - n142) / 3 + 1;
        long[] lArray = new long[n13 * n12 + 63 >>> 6];
        boolean[] blArray2 = new boolean[n13 * n12];
        var frontier = new ArrayList<Integer>();
        int[] nTop = new int[4];
        double[] dTop = new double[4];
        int nTopCount = 0;
        for (int n24 : list) {
            double dH = lowResGrid.height(n24);
            if (nTopCount == 4 && Double.compare(dH, dTop[3]) >= 0) continue;
            int nSlot = nTopCount < 4 ? nTopCount : 3;
            while (nSlot > 0 && Double.compare(dH, dTop[nSlot - 1]) < 0) {
                nTop[nSlot] = nTop[nSlot - 1];
                dTop[nSlot] = dTop[nSlot - 1];
                --nSlot;
            }
            nTop[nSlot] = n24;
            dTop[nSlot] = dH;
            if (nTopCount < 4) {
                ++nTopCount;
            }
        }
        int seed = -1;
        double seedHeight = Double.NaN;
        for (int i = 0; i < nTopCount; ++i) {
            int cell = nTop[i];
            seedHeight = terrainSampler.groundHeight(lowResGrid.worldX(lowResGrid.gi(cell)), lowResGrid.worldZ(lowResGrid.gj(cell)));
            if (!(seedHeight < n4)) continue;
            seed = cell;
            break;
        }
        if (seed < 0) {
            if (Boolean.getBoolean("streamsreflowing.caldiag")) {
                Constants.LOG.info("[SR-FINEFLOOD] floor-dry level={} fill={}", (Object)n4, (Object)list.size());
            }
            return null;
        }
        ArrayList<Integer> arrayList2 = new ArrayList<Integer>();
        for (int n25 : list) {
            if (!isInterior(lowResGrid, blArray, n25, seed)) continue;
            arrayList2.add(n25);
        }
        long sampleStart = System.nanoTime();
        double[] interior = new double[arrayList2.size()];
        int floorCell = seed;
        double floorHeight = seedHeight;
        LowResGrid.parallelFor(interior.length, index -> {
            int cell = arrayList2.get(index);
            interior[index] = cell == floorCell ? floorHeight : terrainSampler.groundHeight(lowResGrid.worldX(lowResGrid.gi(cell)),
                    lowResGrid.worldZ(lowResGrid.gj(cell)));
        });
        timings[7] += System.nanoTime() - sampleStart;
        int n26 = 0;
        for (int index = 0; index < interior.length; index++) {
            int n28 = arrayList2.get(index);
            int n29 = lowResGrid.worldX(lowResGrid.gi(n28));
            int n27 = lowResGrid.worldZ(lowResGrid.gj(n28));
            double d2 = interior[index];
            if (d2 >= (double)n4) {
                ++n26;
                continue;
            }
            if (dArray != null) {
                dArray[0] = dArray[0] + ((double)n4 - d2);
                dArray[1] = dArray[1] + 1.0;
            }
            if (wetHeights != null) wetHeights.add(d2);
            n11 = (n29 - n17 - n22) / 3;
            n10 = (n29 + n17 - n22) / 3;
            n9 = (n27 - n17 - n142) / 3;
            n8 = (n27 + n17 - n142) / 3;
            for (n7 = n9; n7 <= n8; ++n7) {
                for (n6 = n11; n6 <= n10; ++n6) {
                    if (n6 < 0 || n6 >= n13 || n7 < 0 || n7 >= n12 || blArray2[n5 = n7 * n13 + n6]) continue;
                    blArray2[n5] = true;
                    int n30 = n5 >>> 6;
                    lArray[n30] = lArray[n30] | 1L << (n5 & 0x3F);
                    frontier.add(n5);
                }
            }
        }
        if (n26 * 2 > arrayList2.size()) {
            if (Boolean.getBoolean("streamsreflowing.caldiag")) {
                Constants.LOG.info("[SR-FINEFLOOD] interior-dry {}/{} level={} fill={}", n26, arrayList2.size(), n4, list.size());
            }
            return null;
        }
        // 只采从当前水面真正能走到的四邻边。旧预热从整个湖岸向外扫多圈，
        // 会把高岸后面不会参与洪泛的山体也送入精采。并行取高，仍按原队列顺序落掩码。
        int budget = Math.max(4096, 4 * list.size() * (lowResGrid.spacing / 3 + 1) * (lowResGrid.spacing / 3 + 1));
        var next = new ArrayList<Integer>();
        var window = new Window(n22, n142, n13, n12, plateDomain, d);
        var edges = new FloodEdges(window, terrainSampler, n4);
        var single = terrainSampler instanceof SingleLevelSamples samples ? samples : null;
        while (!frontier.isEmpty()) {
            int count = Math.min(budget, frontier.size());
            // 连当前一圈都处理不完时，单水位已经必定失败。
            if (single != null && count < frontier.size()) return null;
            edges.collect(frontier, count, blArray2);
            long started = System.nanoTime();
            if (single != null && single.leaks(frontier, edges.first.size(), blArray2, window, n4)) {
                timings[7] += System.nanoTime() - started;
                return null;
            }
            if (single == null) LowResGrid.parallelForUneven(edges.first.size(), edges::sample);
            else single.sampleWave(edges.first.size(), edges::sample);
            timings[7] += System.nanoTime() - started;
            if (single != null) edges.rememberBlocked(single);
            for (int i = 0; i < edges.size; i++) {
                int target = edges.targets[i];
                double depth = n4 - edges.heights[i];
                if (blArray2[target] || depth < 0) continue;
                blArray2[target] = true;
                if (depth == 0) continue;
                int col = target % n13;
                int row = target / n13;
                if (window.atBorder(col, row)) {
                    if (single != null) single.reachedBorder();
                    if (Boolean.getBoolean("streamsreflowing.caldiag")) {
                        Constants.LOG.info("[SR-FINEFLOOD] border at {},{} level={} fill={}",
                                n22 + col * 3, n142 + row * 3, n4, list.size());
                    }
                    return null;
                }
                if (dArray != null) {
                    dArray[0] += depth;
                    dArray[1]++;
                }
                if (wetHeights != null) wetHeights.add(edges.heights[i]);
                lArray[target >>> 6] |= 1L << (target & 63);
                next.add(target);
            }
            if (count < frontier.size()) {
                if (Boolean.getBoolean("streamsreflowing.caldiag")) {
                    Constants.LOG.info("[SR-FINEFLOOD] budget level={} fill={}", n4, list.size());
                }
                return null;
            }
            budget -= count;
            var old = frontier;
            frontier = next;
            next = old;
            next.clear();
        }
        return new Lake(n4, 0, 3, n22, n142, n13, n12, lArray);
    }

    record Window(int minX, int minZ, int width, int height, PlateDomain domain, double margin) {
        boolean atBorder(int col, int row) {
            if (col <= 0 || col >= width - 1 || row <= 0 || row >= height - 1) return true;
            int x = minX + col * 3;
            int z = minZ + row * 3;
            return !domain.contains(x, z) || domain.borderDistance(x, z) < margin;
        }
    }

    /** 每轮复用同一组边。高岸可以封列，边上有脊只能封当前来向。 */
    private static final class FloodEdges {
        private final int minX, minZ, width, height, level;
        private final TerrainSampler sampler;
        private int[] sources = new int[128];
        private int[] targets = new int[128];
        // 按目标列串起来向，只为当前一圈湖岸留索引。提交仍按原边序，保持水深浮点累加顺序。
        private final IntArrayList first = new IntArrayList();
        private final Int2IntOpenHashMap tail = new Int2IntOpenHashMap();
        private int[] next = new int[128];
        private double[] heights = new double[128];
        private double[] blocked = new double[128];
        private int size;

        FloodEdges(Window window, TerrainSampler sampler, int level) {
            this.minX = window.minX;
            this.minZ = window.minZ;
            this.width = window.width;
            this.height = window.height;
            this.sampler = sampler;
            this.level = level;
            tail.defaultReturnValue(-1);
        }

        void collect(List<Integer> frontier, int count, boolean[] visited) {
            size = 0;
            first.clear();
            tail.clear();
            for (int i = 0; i < count; i++) {
                int source = frontier.get(i);
                int x = source % width;
                int z = source / width;
                if (x > 0 && !visited[source - 1]) add(source, source - 1);
                if (x + 1 < width && !visited[source + 1]) add(source, source + 1);
                if (z > 0 && !visited[source - width]) add(source, source - width);
                if (z + 1 < height && !visited[source + width]) add(source, source + width);
            }
            // 未通过的来向不封列；干岸记作水位（深度零），湿列保留原始高度供换水位重算。
            Arrays.fill(heights, 0, size, Double.POSITIVE_INFINITY);
        }

        private void add(int source, int target) {
            if (size == targets.length) {
                sources = Arrays.copyOf(sources, size * 2);
                targets = Arrays.copyOf(targets, size * 2);
                next = Arrays.copyOf(next, size * 2);
                heights = new double[size * 2];
                blocked = new double[size * 2];
            }
            int prior = tail.put(target, size);
            if (prior < 0) first.add(size);
            else next[prior] = size;
            next[size] = -1;
            sources[size] = source;
            targets[size++] = target;
        }

        void sample(int group) {
            blocked[group] = Double.NaN;
            int i = first.getInt(group);
            int target = targets[i];
            int x = minX + target % width * 3;
            int z = minZ + target / width * 3;
            double ground = sampler.groundHeight(x, z);
            if (!(ground < level)) {
                heights[i] = level;
                return;
            }
            for (int edge = i; edge >= 0; edge = next[edge]) {
                int dx = sources[edge] % width - target % width;
                int dz = sources[edge] / width - target / width;
                if (sampler.groundHeight(x + dx * 2, z + dz * 2) >= level
                        || sampler.groundHeight(x + dx, z + dz) >= level) continue;
                heights[edge] = ground;
                return;
            }
            blocked[group] = ground;
        }

        /** 一圈的来向均有脊时，只保留低地高度。下一圈仍可从其他方向试水。 */
        void rememberBlocked(SingleLevelSamples samples) {
            for (int group = 0; group < first.size(); group++) {
                if (Double.isNaN(blocked[group])) continue;
                int target = targets[first.getInt(group)];
                samples.rememberBlocked(minX + target % width * 3, minZ + target / width * 3, blocked[group]);
            }
        }
    }
}
