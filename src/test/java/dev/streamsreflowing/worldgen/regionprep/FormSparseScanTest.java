package dev.streamsreflowing.worldgen.regionprep;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 用原有完整角点入口对照按需扫描，覆盖嵌套插值、负坐标和数值语义。 */
class FormSparseScanTest {
    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;
    private static final int CELL_HEIGHT = 8;
    private static final int CELL_WIDTH = 4;

    @Test void sparseScansComputeFewerVerticalCornersAndMatchTheCompleteReference() throws Exception {
        var vertical = new FieldForm.Interp(new FieldForm.YGradient(MIN_Y, MAX_Y, 1, -1));
        var horizontal = new FieldForm.FlatCache(
                new FieldForm.Bin(FieldForm.BinOp.MUL, new FieldForm.ZCoord(), new FieldForm.Const(0.003)));
        var density = new FieldForm.Interp(new FieldForm.Bin(FieldForm.BinOp.ADD, vertical, horizontal));
        var form = new FieldForm(density, List.of(), MIN_Y, MAX_Y, CELL_HEIGHT);
        long referenceWork = 0;
        long lazyWork = 0;
        for (boolean pin : List.of(false, true)) for (boolean floats : List.of(false, true)) {
            var reference = new FormEval(form);
            var lazy = new FormEval(form);
            reference.d = lazy.d = pin;
            reference.f = lazy.f = floats;
            for (int column = 0; column < 40; column++) {
                int x = column * 13 - 260;
                int z = column * 17 - 340;
                assertEquals(completeHeight(reference, x, z, 0), height(lazy, x, z, 0), 0,
                        "嵌套插值不能消费前一高度层的插值替换值");
            }
            referenceWork += reference.cornerValueComputations();
            lazyWork += lazy.cornerValueComputations();
        }
        assertTrue(lazyWork < referenceWork, "找到地表后不应继续计算下方未访问角点");
        System.out.printf("FORM_SPARSE_SCAN columns=160 completeCornerValues=%d lazyCornerValues=%d%n",
                referenceWork, lazyWork);
    }

    @Test void aLaterLowerSurfaceExtendsTheCachedLayersInsteadOfReadingUncomputedCorners() throws Exception {
        var form = new FieldForm(new FieldForm.Interp(new FieldForm.YGradient(MIN_Y, MAX_Y, 1, -1)),
                List.of(), MIN_Y, MAX_Y, CELL_HEIGHT);
        var lazy = new FormEval(form);
        var reference = new FormEval(form);
        for (double threshold : new double[] {-0.8, 0, 0.8, -0.5}) {
            assertEquals(completeHeight(reference, -3, -2, threshold), height(lazy, -3, -2, threshold), 0);
        }
        assertEquals(1, lazy.cornerBuilds(), "同单元调整阈值只补充尚未访问的高度层");
        assertTrue(lazy.cornerValueComputations() <= 4L * ((MAX_Y - MIN_Y) / CELL_HEIGHT + 1));
    }

    @Test void mutableExternalCallbacksKeepTheirCompleteSamplingOrder() throws Exception {
        var reads = new java.util.ArrayList<String>();
        var external = new FieldForm.Extern((x, y, z) -> {
            reads.add(x + "," + y + "," + z);
            return 128 - y;
        }, "有状态外部回调");
        var form = new FieldForm(new FieldForm.Interp(external), List.of(), MIN_Y, MAX_Y, CELL_HEIGHT);
        var lazy = new FormEval(form);
        var reference = new FormEval(form);
        double expected = completeHeight(reference, 0, 0, 0);
        var expectedReads = List.copyOf(reads);
        reads.clear();
        assertEquals(expected, height(lazy, 0, 0, 0), 0);
        assertEquals(expectedReads, reads, "外部回调保留完整求值路径和顺序");
        assertEquals(reference.cornerValueComputations(), lazy.cornerValueComputations());
    }

    @Test void disablingInterpolationAndReturningToTheCachedCellPreservesTheDensitySemantics() throws Exception {
        var form = new FieldForm(new FieldForm.Interp(new FieldForm.YGradient(MIN_Y, MAX_Y, 1, -1)),
                List.of(), MIN_Y, MAX_Y, CELL_HEIGHT);
        var eval = new FormEval(form);
        var reference = new FormEval(form);
        double expected = completeHeight(reference, -3, 2, 0);
        assertEquals(expected, height(eval, -3, 2, 0), 0);
        eval.e = false;
        double direct = reference.surfaceHeightFromCorners(List.of(), new double[0][], -3, 2,
                MIN_Y, MAX_Y, CELL_HEIGHT, CELL_WIDTH, 0, 0);
        assertEquals(direct, height(eval, -3, 2, 0), 0);
        eval.e = true;
        assertEquals(expected, height(eval, -3, 2, 0), 0);
        assertEquals(1, eval.cornerBuilds());
    }

    static double height(FormEval eval, int x, int z, double threshold) {
        return eval.surfaceHeight(x, z, MIN_Y, MAX_Y, CELL_HEIGHT, CELL_WIDTH, threshold, new double[49]);
    }

    /** 直接使用原有全角点编译与求高入口，参考路径不调用待测的 surfaceHeight。 */
    static double completeHeight(FormEval eval, int x, int z, double threshold) throws Exception {
        return completeHeight(eval, x, z, MIN_Y, MAX_Y, CELL_HEIGHT, CELL_WIDTH, threshold);
    }

    @SuppressWarnings("unchecked")
    static double completeHeight(FormEval eval, int x, int z, int minY, int maxY,
            int cellHeight, int cellWidth, double threshold) throws Exception {
        var markersMethod = FormEval.class.getDeclaredMethod("a");
        markersMethod.setAccessible(true);
        var markers = (List<FieldForm.Interp>) markersMethod.invoke(eval);
        var corners = eval.markerCorners(markers, x, z, minY, maxY, cellHeight, cellWidth);
        return eval.surfaceHeightFromCorners(markers, corners, x, z, minY, maxY,
                cellHeight, cellWidth, threshold, 0);
    }

    /** 固定纯密度树的旧单元缓存参照，命中时仍保留完整高度角点。 */
    static final class CompleteReference {
        final FormEval eval;
        private final List<FieldForm.Interp> markers;
        private Cell previous;
        private double[][] corners;

        private record Cell(int x, int z, int minY, int maxY, int height, int width,
                            boolean pin, boolean floats) {}

        @SuppressWarnings("unchecked")
        CompleteReference(FieldForm form) throws Exception {
            eval = new FormEval(form);
            var markersMethod = FormEval.class.getDeclaredMethod("a");
            markersMethod.setAccessible(true);
            markers = (List<FieldForm.Interp>) markersMethod.invoke(eval);
        }

        double height(int x, int z, int minY, int maxY, int cellHeight, int cellWidth, double threshold) {
            var cell = new Cell(Math.floorDiv(x, cellWidth), Math.floorDiv(z, cellWidth), minY, maxY,
                    cellHeight, cellWidth, eval.d, eval.f);
            if (!cell.equals(previous)) {
                corners = eval.markerCorners(markers, x, z, minY, maxY, cellHeight, cellWidth);
                previous = cell;
            }
            return eval.surfaceHeightFromCorners(markers, corners, x, z, minY, maxY,
                    cellHeight, cellWidth, threshold, 0);
        }
    }
}
