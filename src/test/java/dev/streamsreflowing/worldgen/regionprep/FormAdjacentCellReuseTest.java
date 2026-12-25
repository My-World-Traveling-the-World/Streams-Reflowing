package dev.streamsreflowing.worldgen.regionprep;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 相邻单元仅复用相同坐标的角点，原有完整求值入口独立校验输出。 */
class FormAdjacentCellReuseTest {
    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;
    private static final int CELL_HEIGHT = 8;
    private static final int CELL_WIDTH = 4;

    @Test void axisMovesReuseTwoColumnsAcrossNegativeAndPositiveBoundaries() {
        var form = gradientForm();
        var eval = new FormEval(form);
        int[][] columns = {
                {-12, -4}, {-8, -4}, {-4, -4}, {0, -4}, {4, -4},
                {0, -4}, {-4, -4}, {-8, -4}, {-12, -4},
                {-12, -8}, {-12, -12}, {-12, -8}, {-12, -4}, {-12, 0}, {-12, 4}
        };
        assertEquals(128, height(eval, columns[0][0], columns[0][1]), 0);
        long initial = eval.cornerValueComputations();
        for (int index = 1; index < columns.length; index++) {
            long before = eval.cornerValueComputations();
            assertEquals(128, height(eval, columns[index][0], columns[index][1]), 0);
            assertEquals(initial / 2, eval.cornerValueComputations() - before,
                    "沿边移动只补两条新角点列，反向返回同样保留共享边");
        }
        assertEquals(columns.length, eval.cornerBuilds());
        System.out.printf("FORM_ADJACENT_AXIS columns=%d previousCornerValues=%d sharedCornerValues=%d%n",
                columns.length, initial * columns.length, eval.cornerValueComputations());
    }

    @Test void diagonalMovesReuseOneColumnAndFarMovesDiscardAllFour() {
        var eval = new FormEval(gradientForm());
        int[][] columns = {{-8, -8}, {-4, -4}, {0, 0}, {4, 4}, {0, 0}, {-4, 4}, {0, 0}};
        height(eval, columns[0][0], columns[0][1]);
        long initial = eval.cornerValueComputations();
        for (int index = 1; index < columns.length; index++) {
            long before = eval.cornerValueComputations();
            assertEquals(128, height(eval, columns[index][0], columns[index][1]), 0);
            assertEquals(initial * 3 / 4, eval.cornerValueComputations() - before);
        }
        for (int[] column : new int[][] {{100, 100}, {-8, -8}}) {
            long before = eval.cornerValueComputations();
            assertEquals(128, height(eval, column[0], column[1]), 0);
            assertEquals(initial, eval.cornerValueComputations() - before,
                    "远离后返回不保留额外单元，也不能读回旧数组的未完成层");
        }
    }

    @Test void nestedMarkersAndNumericModesMatchCompleteCornersWhileExtendingDifferentDepths() throws Exception {
        var nested = new FieldForm.Interp(new FieldForm.YGradient(MIN_Y, MAX_Y, 1, -1));
        var density = new FieldForm.Interp(new FieldForm.Bin(FieldForm.BinOp.ADD, nested,
                new FieldForm.FlatCache(new FieldForm.Bin(FieldForm.BinOp.MUL,
                        new FieldForm.ZCoord(), new FieldForm.Const(0.013)))));
        var form = new FieldForm(density, List.of(), MIN_Y, MAX_Y, CELL_HEIGHT);
        var actual = new FormEval(form);
        var complete = new FormEval(form);
        var previous = new SingleCellReference(form);
        int[][] columns = {
                {-8, -8}, {-7, -7}, {-4, -8}, {0, -4}, {-4, 0}, {-8, -4},
                {-4, -4}, {-3, -3}, {0, 0}, {128, 128}, {-4, -4}
        };
        for (boolean pin : List.of(false, true)) for (boolean floats : List.of(false, true)) {
            actual.d = complete.d = previous.eval.d = pin;
            actual.f = complete.f = previous.eval.f = floats;
            for (int index = 0; index < columns.length; index++) {
                int x = columns[index][0], z = columns[index][1];
                double threshold = switch (index % 3) { case 0 -> -0.5; case 1 -> 0.5; default -> 0; };
                double expected = FormSparseScanTest.completeHeight(complete, x, z, threshold);
                assertEquals(expected, height(actual, x, z, threshold), 0);
                assertEquals(expected, previous.height(x, z, threshold), 0);
            }
        }
        assertTrue(actual.cornerValueComputations() < previous.eval.cornerValueComputations(),
                "收益应与已有纵向按需和单元内复用比较");
        System.out.printf("FORM_ADJACENT_NESTED columns=%d previousCornerValues=%d sharedCornerValues=%d%n",
                columns.length * 4, previous.eval.cornerValueComputations(), actual.cornerValueComputations());
    }

    @Test void changingNumericModesOrBoundsRebuildsEveryCornerColumn() {
        var form = gradientForm();
        var eval = new FormEval(form);
        height(eval, -4, -4);
        long initial = eval.cornerValueComputations();
        eval.d = false;
        long before = eval.cornerValueComputations();
        assertEquals(height(fresh(form, false, false), 0, -4), height(eval, 0, -4), 0);
        assertEquals(initial, eval.cornerValueComputations() - before);
        eval.f = true;
        before = eval.cornerValueComputations();
        assertEquals(height(fresh(form, false, true), 4, -4), height(eval, 4, -4), 0);
        assertEquals(initial, eval.cornerValueComputations() - before);
        var reference = fresh(form, false, true);
        assertEquals(reference.surfaceHeight(8, -4, -32, 288, 8, 4, 0, new double[41]),
                eval.surfaceHeight(8, -4, -32, 288, 8, 4, 0, new double[41]), 0);
        assertEquals(reference.cornerValueComputations(), eval.cornerValueComputations() - before - initial);
        for (int[] size : new int[][] {{4, 4}, {8, 8}, {8, 4}}) {
            reference = fresh(form, false, true);
            assertEquals(reference.surfaceHeight(12, -4, MIN_Y, MAX_Y, size[0], size[1], 0,
                            new double[(MAX_Y - MIN_Y) / size[0] + 1]),
                    eval.surfaceHeight(12, -4, MIN_Y, MAX_Y, size[0], size[1], 0,
                            new double[(MAX_Y - MIN_Y) / size[0] + 1]), 0);
        }
    }

    @Test void manyMovesRetainOnlyTheOriginalFourCornerValueArrays() throws Exception {
        var eval = new FormEval(gradientForm());
        height(eval, -4, -4);
        var buffer = FormEval.class.getDeclaredField("w");
        buffer.setAccessible(true);
        var initial = (double[][]) buffer.get(eval);
        var rows = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<double[], Boolean>());
        rows.addAll(java.util.Arrays.asList(initial));
        assertEquals(4, rows.size());
        var random = new java.util.Random(20261225);
        int x = -4, z = -4;
        for (int index = 0; index < 1000; index++) {
            x += (random.nextInt(3) - 1) * CELL_WIDTH;
            z += (random.nextInt(3) - 1) * CELL_WIDTH;
            assertEquals(128, height(eval, x, z), 0);
            var current = (double[][]) buffer.get(eval);
            assertEquals(4, current.length);
            for (var row : current) assertTrue(rows.contains(row),
                    "移动单元只交换原有四条列的数组，不能累积新的角点值缓存");
        }
    }

    @Test void publicCornerOperationsBetweenAdjacentQueriesPreserveThePrivateCachedColumns() throws Exception {
        var inner = new FieldForm.Interp(new FieldForm.YGradient(MIN_Y, MAX_Y, 1, -1));
        var form = new FieldForm(new FieldForm.Interp(new FieldForm.Bin(FieldForm.BinOp.ADD,
                inner, new FieldForm.Bin(FieldForm.BinOp.MUL,
                        new FieldForm.ZCoord(), new FieldForm.Const(0.003)))),
                List.of(), MIN_Y, MAX_Y, CELL_HEIGHT);
        var actual = new FormEval(form);
        var reference = new FormEval(form);
        height(actual, -8, -8);
        for (boolean pin : List.of(false, true)) for (boolean floats : List.of(false, true)) {
            actual.d = reference.d = pin;
            actual.f = reference.f = floats;
            for (int[] column : new int[][] {{-4, -8}, {0, -4}, {-4, 0}, {-8, -4}}) {
                var subset = List.of(inner);
                var corners = actual.markerCorners(subset, 129, -257,
                        MIN_Y, MAX_Y, CELL_HEIGHT, CELL_WIDTH);
                actual.refineCorners(subset, corners, 129, -257,
                        MIN_Y, CELL_HEIGHT, CELL_WIDTH, 0, (MAX_Y - MIN_Y) / CELL_HEIGHT);
                actual.surfaceHeightFromCorners(subset, corners, 129, -257,
                        MIN_Y, MAX_Y, CELL_HEIGHT, CELL_WIDTH, 0, 0);
                assertEquals(FormSparseScanTest.completeHeight(reference, column[0], column[1], 0),
                        height(actual, column[0], column[1]), 0);
            }
        }
    }

    @Test void failedPartialFillDiscardsRetainedAndNewCornerColumns() throws Exception {
        int[] permutation = new int[256];
        for (int index = 0; index < permutation.length; index++) permutation[index] = index;
        var perlin = new FieldForm.PerlinState(1, 1, new double[]{1},
                new int[][]{permutation}, new double[]{0}, new double[]{0}, new double[]{0});
        var noise = new FieldForm.NoiseState("角点异常", false, perlin, perlin, 1);
        var density = new FieldForm.Interp(new FieldForm.Bin(FieldForm.BinOp.ADD,
                new FieldForm.YGradient(MIN_Y, MAX_Y, 1, -1),
                new FieldForm.RangeChoice(new FieldForm.ZCoord(), -100, 0,
                        new FieldForm.Const(0), new FieldForm.NoiseNode(0, 0.1, 0.1))));
        var form = new FieldForm(density, List.of(noise), MIN_Y, MAX_Y, CELL_HEIGHT);
        var eval = new FormEval(form);
        height(eval, -4, -8);
        long beforeFailure = eval.cornerValueComputations();
        perlin.perm[0] = new int[1];
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> height(eval, 0, -4));
        assertTrue(eval.cornerValueComputations() > beforeFailure,
                "异常前至少已完成一条新角点列，覆盖部分填充的失效");
        perlin.perm[0] = permutation;
        long beforeRetry = eval.cornerValueComputations();
        var reference = new FormEval(form);
        assertEquals(FormSparseScanTest.completeHeight(reference, 0, -4, 0), height(eval, 0, -4), 0);
        var fresh = new FormEval(form);
        height(fresh, 0, -4);
        assertEquals(fresh.cornerValueComputations(), eval.cornerValueComputations() - beforeRetry,
                "失败后不能复用任何部分角点");
    }

    @Test void adjacentCellsKeepTheCompleteExternalCallbackOrder() throws Exception {
        var reads = new ArrayList<String>();
        var form = new FieldForm(new FieldForm.Interp(new FieldForm.Extern((x, y, z) -> {
            reads.add(x + "," + y + "," + z);
            return 128 - y;
        }, "有状态相邻单元")), List.of(), MIN_Y, MAX_Y, CELL_HEIGHT);
        var actual = new FormEval(form);
        var reference = new FormEval(form);
        for (int[] column : new int[][] {{-4, -4}, {0, -4}, {4, 0}, {0, -4}}) {
            reads.clear();
            double expected = FormSparseScanTest.completeHeight(reference, column[0], column[1], 0);
            var expectedReads = List.copyOf(reads);
            reads.clear();
            assertEquals(expected, height(actual, column[0], column[1]), 0);
            assertEquals(expectedReads, reads);
        }
        assertEquals(reference.cornerValueComputations(), actual.cornerValueComputations());
    }

    private static FieldForm gradientForm() {
        return new FieldForm(new FieldForm.Interp(new FieldForm.YGradient(MIN_Y, MAX_Y, 1, -1)),
                List.of(), MIN_Y, MAX_Y, CELL_HEIGHT);
    }

    private static FormEval fresh(FieldForm form, boolean pin, boolean floats) {
        var eval = new FormEval(form);
        eval.d = pin;
        eval.f = floats;
        return eval;
    }

    private static double height(FormEval eval, int x, int z) {
        return height(eval, x, z, 0);
    }

    private static double height(FormEval eval, int x, int z, double threshold) {
        return eval.surfaceHeight(x, z, MIN_Y, MAX_Y, CELL_HEIGHT, CELL_WIDTH, threshold, new double[49]);
    }

    /** 保留原有纵向按需扫描，仅在跨单元时清除上一单元，作为本批工作量参照。 */
    static final class SingleCellReference {
        final FormEval eval;
        private final Field cachedCorners;
        private int previousX = Integer.MIN_VALUE;
        private int previousZ = Integer.MIN_VALUE;

        SingleCellReference(FieldForm form) throws Exception {
            eval = new FormEval(form);
            cachedCorners = FormEval.class.getDeclaredField("cachedCorners");
            cachedCorners.setAccessible(true);
        }

        double height(int x, int z, double threshold) throws Exception {
            return height(x, z, MIN_Y, MAX_Y, CELL_HEIGHT, CELL_WIDTH, threshold);
        }

        double height(int x, int z, int minY, int maxY, int cellHeight, int cellWidth,
                double threshold) throws Exception {
            int cellX = Math.floorDiv(x, cellWidth), cellZ = Math.floorDiv(z, cellWidth);
            if (cellX != previousX || cellZ != previousZ) cachedCorners.set(eval, null);
            previousX = cellX;
            previousZ = cellZ;
            return eval.surfaceHeight(x, z, minY, maxY, cellHeight, cellWidth, threshold,
                    new double[(maxY - minY) / cellHeight + 1]);
        }
    }
}
