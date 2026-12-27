package dev.streamsreflowing.core.river;

import dev.streamsreflowing.core.grid.LowResGrid;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import java.util.Arrays;

/** 从盆内种子找最低出水口，只为正在扩展的区域取精确地面。 */
final class BasinSpill {
    private static final int TILE = 5;
    private final LowResGrid grid;
    private final TerrainSampler sampler;
    private final int left, top, width, height;
    private final int[] dx, dz;
    private final double[] ground;
    private final boolean[] valid;
    private final boolean[] sampled;
    private final int[] pending;
    private int count;
    private int exactRequests;

    BasinSpill(LowResGrid grid, TerrainSampler sampler, int left, int top, int width, int height,
               int[] dx, int[] dz, double[] ground, boolean[] valid) {
        this.grid = grid;
        this.sampler = sampler;
        this.left = left;
        this.top = top;
        this.width = width;
        this.height = height;
        this.dx = dx;
        this.dz = dz;
        this.ground = ground;
        this.valid = valid;
        this.sampled = new boolean[ground.length];
        this.pending = new int[ground.length];
    }

    double find(int seed) {
        // 路径代价是沿途最高地面，反向从种子出发与从所有边界出发得到的最低溢流面相同。
        // 某格第一次入堆的前驱代价最小，再从别处进入也降不下该格的地面高度。
        var heap = new DoubleMinHeap();
        var seen = new boolean[ground.length];
        queueTile(seed);
        if (!samplePending()) return completeWindow(seed);
        seen[seed] = true;
        heap.add(ground[seed], seed);
        while (!heap.isEmpty()) {
            int cell = heap.value();
            double spill = heap.key();
            heap.pop();
            if (boundary(cell)) {
                // 所有能从种子以严格低于溢流面的路径到达的格及其八邻均已取高。
                // 之后选低点、各水位扩池只走这部分；显式封住未采格，不能把默认零当低地。
                for (int i = 0; i < valid.length; i++) valid[i] &= sampled[i];
                return spill;
            }
            for (int i = 0; i < 8; i++) queueTile(cell + dx[i] + dz[i] * width);
            if (!samplePending()) return completeWindow(seed);
            for (int i = 0; i < 8; i++) {
                int next = cell + dx[i] + dz[i] * width;
                if (seen[next]) continue;
                seen[next] = true;
                heap.add(Math.max(spill, ground[next]), next);
            }
        }
        return completeWindow(seed);
    }

    int exactRequests() { return exactRequests; }

    private boolean boundary(int cell) {
        int x = cell % width, z = cell / width;
        if (x == 0 || z == 0 || x == width - 1 || z == height - 1) return true;
        for (int i = 0; i < 8; i++) {
            if (!valid[cell + dx[i] + dz[i] * width]) return true;
        }
        return false;
    }

    /** 多列成批交给现有采样池，避免每扩一格就等待一次线程交接。 */
    private void queueTile(int cell) {
        if (sampled[cell]) return;
        int x0 = cell % width / TILE * TILE;
        int z0 = cell / width / TILE * TILE;
        for (int z = z0; z < Math.min(height, z0 + TILE); z++) {
            for (int x = x0; x < Math.min(width, x0 + TILE); x++) {
                int index = z * width + x;
                if (!valid[index]) continue;
                sampled[index] = true;
                pending[count++] = index;
            }
        }
    }

    private boolean samplePending() {
        if (count == 0) return true;
        LowResGrid.parallelFor(count, i -> {
            int cell = pending[i];
            ground[cell] = sampler.groundHeightExact(grid.worldX(left + cell % width), grid.worldZ(top + cell / width));
        });
        int sampledCount = count;
        exactRequests += sampledCount;
        count = 0;
        for (int i = 0; i < sampledCount; i++) {
            double value = ground[pending[i]];
            if (!Double.isFinite(value) || value == Double.MAX_VALUE) return false;
        }
        return true;
    }

    /** 非有限地形仍沿用完整窗口和原来的边界向内传播顺序，已经读过的位置无需再次取高。 */
    private double completeWindow(int seed) {
        for (int i = 0; i < valid.length; i++) if (valid[i] && !sampled[i]) pending[count++] = i;
        samplePending();
        var costs = new double[ground.length];
        Arrays.fill(costs, Double.MAX_VALUE);
        var heap = new DoubleMinHeap();
        for (int i = 0; i < valid.length; i++) {
            if (!valid[i] || !boundary(i)) continue;
            costs[i] = ground[i];
            heap.add(costs[i], i);
        }
        while (!heap.isEmpty()) {
            int cell = heap.value();
            double cost = heap.key();
            heap.pop();
            if (cell == seed) break;
            if (cost > costs[cell] + 1.0E-9) continue;
            for (int i = 0; i < 8; i++) {
                int x = cell % width + dx[i], z = cell / width + dz[i];
                if (x < 0 || x >= width || z < 0 || z >= height) continue;
                int next = x + z * width;
                if (!valid[next]) continue;
                double candidate = Math.max(costs[cell], ground[next]);
                if (!(candidate < costs[next])) continue;
                costs[next] = candidate;
                heap.add(candidate, next);
            }
        }
        return costs[seed];
    }
}
