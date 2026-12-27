package dev.streamsreflowing.core.river;

import dev.streamsreflowing.core.grid.LowResGrid;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.atomic.AtomicIntegerArray;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 用整窗阈值连通性独立核对最低溢流面及后续水位所需的全部列。 */
class BasinSpillTest {
    private static final int[] DX = {1, 1, 0, -1, -1, -1, 0, 1};
    private static final int[] DZ = {0, 1, 1, 1, 0, -1, -1, -1};
    private final LowResGrid grid = FineLakeRefinerTest.grid((x, z) -> 79);

    @Test void randomBasinsPreserveTheFirstEscapeLevelAndAllLowerConnectedCells() {
        var random = new Random(231117);
        int full = 0, sampled = 0;
        for (int round = 0; round < 96; round++) {
            int w = 17 + random.nextInt(16), h = 17 + random.nextInt(16);
            int seed = w / 2 + h / 2 * w;
            double[] heights = new double[w * h];
            boolean[] valid = new boolean[w * h];
            for (int i = 0; i < heights.length; i++) {
                int x = i % w, z = i / w;
                valid[i] = x >= round % 4 && z < h - round % 3;
                if (valid[i]) full++;
                heights[i] = random.nextInt(21) - 10 + (round % 2 == 0 ? 0 : random.nextDouble());
            }
            heights[seed] = round % 4 == 0 ? 0 : -12;
            sampled += verify(w, h, seed, heights, valid);
        }
        System.out.printf("Basin spill exact columns full=%d sampled=%d%n", full, sampled);
        assertTrue(sampled < full);
    }

    @Test void nonFiniteInputFallsBackToTheWholeWindowWithoutResampling() {
        int w = 24;
        double[] heights = new double[w * w];
        boolean[] valid = new boolean[w * w];
        Arrays.fill(heights, 75);
        Arrays.fill(valid, true);
        int seed = 12 * w + 12;
        heights[seed] = 42;
        heights[seed + 1] = Double.NaN;
        assertEquals(w * w, verify(w, w, seed, heights, valid));
    }

    private int verify(int w, int h, int seed, double[] heights, boolean[] valid) {
        var reads = new AtomicIntegerArray(heights.length);
        var terrain = new TerrainSampler() {
            @Override public double height(int x, int z) { return fail("重识别须走精确地面入口"); }
            @Override public double groundHeightExact(int x, int z) {
                int i = (x - grid.worldX(-8)) / grid.spacing + (z - grid.worldZ(-7)) / grid.spacing * w;
                reads.incrementAndGet(i);
                return heights[i];
            }
        };
        var sampled = new double[w * h];
        var present = valid.clone();
        double spill = new BasinSpill(grid, terrain, -8, -7, w, h, DX, DZ, sampled, present).find(seed);
        boolean[] interior = new boolean[w * h];
        assertTrue(escapes(w, h, seed, spill, heights, valid, new boolean[w * h]));
        assertFalse(escapes(w, h, seed, Math.nextDown(spill), heights, valid, interior));
        int count = 0;
        for (int i = 0; i < heights.length; i++) {
            if (interior[i]) assertTrue(present[i], "低水位可达列不得漏采");
            if (present[i]) {
                assertTrue(valid[i]);
                assertEquals(heights[i], sampled[i]);
                count++;
            }
            assertEquals(present[i] ? 1 : 0, reads.get(i));
        }
        return count;
    }

    private static boolean escapes(int w, int h, int seed, double level, double[] heights, boolean[] valid,
                                   boolean[] reached) {
        if (heights[seed] > level) return false;
        var queue = new ArrayDeque<Integer>();
        queue.add(seed);
        reached[seed] = true;
        while (!queue.isEmpty()) {
            int current = queue.remove();
            for (int i = 0; i < DX.length; i++) {
                int x = current % w + DX[i], z = current / w + DZ[i];
                if (x < 0 || z < 0 || x >= w || z >= h) return true;
                int next = x + z * w;
                if (!valid[next]) return true;
                if (reached[next] || !(heights[next] <= level)) continue;
                reached[next] = true;
                queue.add(next);
            }
        }
        return false;
    }
}
