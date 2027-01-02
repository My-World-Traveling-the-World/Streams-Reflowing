package dev.streamsreflowing.worldgen.regionprep;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

/** 逐列冷求值对照同单元复用，覆盖负坐标、语义切换和线程隔离。 */
class FormCellReuseTest {
    @Test void sharedNoiseMatchesIndependentBranchesAcrossPinsLayersAndStampRollover() throws Exception {
        var source = form();
        var noise = new FieldForm.NoiseNode(0, 0.12, 0.09);
        var shared = new FieldForm.Interp(new FieldForm.Bin(FieldForm.BinOp.ADD, noise,
                new FieldForm.Bin(FieldForm.BinOp.ADD, new FieldForm.FlatCache(noise), noise)));
        var copies = new FieldForm.Interp(new FieldForm.Bin(FieldForm.BinOp.ADD,
                new FieldForm.NoiseNode(0, 0.12, 0.09),
                new FieldForm.Bin(FieldForm.BinOp.ADD,
                        new FieldForm.FlatCache(new FieldForm.NoiseNode(0, 0.12, 0.09)),
                        new FieldForm.NoiseNode(0, 0.12, 0.09))));
        var actual = new FormEval(new FieldForm(shared, source.noises, -32, 128, 8));
        var reference = new FormEval(new FieldForm(copies, source.noises, -32, 128, 8));
        var stamp = FormEval.class.getDeclaredField("pointStamp");
        stamp.setAccessible(true);
        for (boolean pin : List.of(true, false)) for (boolean floats : List.of(true, false)) {
            actual.d = reference.d = pin;
            actual.f = reference.f = floats;
            stamp.setInt(actual, Integer.MIN_VALUE + 4);
            // 选 3 格单元，保证 FlatCache 的四格对齐会落到不同 XZ。
            var expected = reference.markerCorners(List.of(copies), -7, 10, -32, 128, 8, 3);
            var computed = actual.markerCorners(List.of(shared), -7, 10, -32, 128, 8, 3);
            for (int column = 0; column < 4; column++) assertArrayEquals(expected[column], computed[column]);
            assertEquals(height(reference, -7, 10), height(actual, -7, 10));
        }
    }

    private static FieldForm form() {
        int[] permutation = new int[256];
        for (int i = 0; i < 256; i++) permutation[i] = i;
        var random = new Random(20261224);
        for (int i = 255; i > 0; i--) {
            int other = random.nextInt(i + 1);
            int value = permutation[i]; permutation[i] = permutation[other]; permutation[other] = value;
        }
        var perlin = new FieldForm.PerlinState(0.5, 1.0, new double[]{1},
                new int[][]{permutation}, new double[]{0}, new double[]{0}, new double[]{0});
        var noise = new FieldForm.NoiseState("单元对照", false, perlin, perlin, 1);
        var density = new FieldForm.Bin(FieldForm.BinOp.ADD,
                new FieldForm.YGradient(-32, 128, 1.5, -1.5),
                new FieldForm.NoiseNode(0, 0.12, 0.09));
        return new FieldForm(new FieldForm.Interp(density), List.of(noise), -32, 128, 8);
    }

    private static double height(FormEval eval, int x, int z) {
        return eval.surfaceHeight(x, z, -32, 128, 8, 4, 0, new double[21]);
    }

    @Test void sixteenColumnsUseOneCornerBuildAndMatchColdEvaluationExactly() {
        var form = form();
        var cached = new FormEval(form);
        for (int z = -4; z < 0; z++) for (int x = -8; x < -4; x++) {
            assertEquals(height(new FormEval(form), x, z), height(cached, x, z), 0);
        }
        assertEquals(1, cached.cornerBuilds());
        height(cached, -4, -4);
        assertEquals(2, cached.cornerBuilds(), "跨过负单元边界必须重新计算");
    }

    @Test void differentBoundsAndNumericSemanticsInvalidateTheCorners() {
        var form = form();
        var cached = new FormEval(form);
        height(cached, 0, 0);
        cached.d = false;
        var cold = new FormEval(form);
        cold.d = false;
        assertEquals(height(cold, 1, 1), height(cached, 1, 1));
        assertEquals(2, cached.cornerBuilds());
        cached.f = true;
        cold.f = true;
        assertEquals(height(cold, 2, 2), height(cached, 2, 2));
        assertEquals(3, cached.cornerBuilds());
        assertEquals(cold.surfaceHeight(2, 2, -16, 112, 8, 4, 0, new double[17]),
                cached.surfaceHeight(2, 2, -16, 112, 8, 4, 0, new double[17]));
        assertEquals(4, cached.cornerBuilds());
    }

    @Test void externalCallbacksAreReevaluatedEvenWithinTheSameCell() {
        double[] top = {20};
        var external = new FieldForm.Extern((x, y, z) -> top[0] - y, "可变宿主");
        var form = new FieldForm(new FieldForm.Interp(external), List.of(), -32, 128, 8);
        var eval = new FormEval(form);
        double before = height(eval, 0, 0);
        top[0] = 70;
        assertTrue(height(eval, 1, 1) > before);
        assertEquals(2, eval.cornerBuilds());
    }

    @Test void samplerRetainsThreadLocalEvaluatorsAcrossConcurrentDenseQueries() throws Exception {
        var form = form();
        var sampler = new FormSampler((x, z) -> 64, form, -32, 128, 8, 4, 0, 63);
        try (var workers = Executors.newFixedThreadPool(4)) {
            var tasks = new java.util.ArrayList<java.util.concurrent.Callable<Void>>();
            for (int lane = 0; lane < 4; lane++) {
                final int offset = lane * 16 - 32;
                tasks.add(() -> {
                    for (int x = offset; x < offset + 8; x++) for (int z = -4; z < 4; z++)
                        assertEquals(height(new FormEval(form), x, z), sampler.height(x, z));
                    return null;
                });
            }
            for (var result : workers.invokeAll(tasks)) result.get();
        }
    }
}
