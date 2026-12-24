package dev.streamsreflowing.worldgen.compat;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class RtfCellAccessTest {
    public static final Object RIVER = new Object();
    public static final class Cell {
        public float height;
        public Object terrain;
        public float riverWaterLevel;
    }
    public static final class Lookup {
        public Cell applyCell(Cell cell, int x, int z, boolean cache) {
            assertFalse(cache);
            cell.height = (x - z) / 1000.0f;
            cell.terrain = x < 0 ? RIVER : null;
            cell.riverWaterLevel = cell.height + 0.025f;
            return cell;
        }
    }
    private static RtfCellAccess access() throws Exception {
        return new RtfCellAccess(Lookup.class.getMethod("applyCell", Cell.class, int.class, int.class, boolean.class),
                Cell.class.getField("height"), Cell.class.getField("terrain"),
                Cell.class.getField("riverWaterLevel"), RIVER);
    }

    @Test void boundAccessMatchesReflectiveFloatSemanticsAndOptionalRiverData() throws Exception {
        var lookup = new Lookup();
        var access = access();
        for (int x : new int[]{-1234, -1, 0, 4097}) for (int z : new int[]{-97, 0, 34}) {
            var expected = lookup.applyCell(new Cell(), x, z, false);
            var actual = access.sample(lookup, new Cell(), x, z, 384);
            assertEquals(expected.height * 384, actual.height());
            assertEquals(expected.terrain == RIVER, actual.river());
            if (actual.river()) assertEquals(expected.riverWaterLevel * 384, actual.riverSurface());
            else assertTrue(Float.isNaN(actual.riverSurface()));
        }
    }

    @Test void bindingIsSharedWhileMutableCellsRemainThreadLocal() throws Exception {
        var access = access();
        var lookup = new Lookup();
        try (var workers = Executors.newFixedThreadPool(4)) {
            var tasks = new java.util.ArrayList<java.util.concurrent.Callable<Void>>();
            for (int lane = 0; lane < 4; lane++) {
                final int offset = lane * 100;
                tasks.add(() -> {
                    var cell = new Cell();
                    for (int x = offset; x < offset + 100; x++) {
                        var sample = access.sample(lookup, cell, -x, x, 320);
                        assertEquals((-2 * x / 1000.0f) * 320, sample.height());
                    }
                    return null;
                });
            }
            for (var result : workers.invokeAll(tasks)) result.get();
        }
    }
}
