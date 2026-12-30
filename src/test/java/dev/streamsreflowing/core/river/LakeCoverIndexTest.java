package dev.streamsreflowing.core.river;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LakeCoverIndexTest {
    @Test
    void diskTouchMatchesEveryColumnIncludingCellCornersAndNegativeCoordinates() {
        for (int spacing : new int[]{1, 2, 3, 4, 7, 8, 16}) {
            Lake lake = lake(-57, -29, spacing, 11, 7, 0);
            for (int x = -74; x <= 125; x++) {
                for (int z = -46; z <= 91; z++) {
                    assertEquals(touchesByColumns(lake, x, z), lake.touchesDisk(x, z, 4),
                            "spacing=" + spacing + " x=" + x + " z=" + z);
                }
            }
        }
    }

    private static boolean touchesByColumns(Lake lake, int x, int z) {
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                if (dx * dx + dz * dz <= 16 && lake.covers(x + dx, z + dz)) return true;
            }
        }
        return false;
    }

    @Test
    void indexedHitsMatchFullScanAcrossNegativeCoordinatesAndBucketEdges() {
        List<Lake> lakes = List.of(
                lake(-129, -65, 8, 20, 12, 0),
                lake(-33, 31, 7, 18, 15, 1),
                lake(57, -95, 16, 12, 10, 2),
                lake(8, 8, 8, 16, 16, 3));
        LakeCoverIndex index = new LakeCoverIndex(lakes);

        for (int x = -220; x <= 220; x++) {
            for (int z = -220; z <= 220; z++) {
                assertEquals(fullScanHits(lakes, x, z), indexedHits(lakes, index, x, z),
                        "indexed lake hits at " + x + "," + z);
            }
        }
    }

    @Test
    void overlappingLakesKeepInputOrderAndEmptyIndexHasNoEntries() {
        List<Lake> overlapping = List.of(
                fullLake(-8, -8),
                fullLake(-8, -8),
                fullLake(-8, -8));
        LakeCoverIndex overlapIndex = new LakeCoverIndex(overlapping);
        assertEquals(List.of(0, 1, 2), indexedHits(overlapping, overlapIndex, 0, 0));

        LakeCoverIndex emptyIndex = new LakeCoverIndex(List.of());
        assertEquals(0, emptyIndex.from(emptyIndex.bucket(0, 0)));
        assertEquals(0, emptyIndex.to(emptyIndex.bucket(0, 0)));
        assertEquals(-1, emptyIndex.bucket(-1, 0));
    }

    private static List<Integer> fullScanHits(List<Lake> lakes, int x, int z) {
        List<Integer> matches = new ArrayList<>();
        for (int index = 0; index < lakes.size(); index++) {
            if (lakes.get(index).covers(x, z)) {
                matches.add(index);
            }
        }
        return matches;
    }

    private static List<Integer> indexedHits(List<Lake> lakes, LakeCoverIndex index, int x, int z) {
        List<Integer> matches = new ArrayList<>();
        int bucket = index.bucket(x, z);
        for (int position = index.from(bucket); position < index.to(bucket); position++) {
            int lakeIndex = index.item(position);
            if (lakes.get(lakeIndex).covers(x, z)) {
                matches.add(lakeIndex);
            }
        }
        return matches;
    }

    private static Lake lake(int cellMinX, int cellMinZ, int spacing,
                             int cellsWide, int cellsHigh, int maskVariant) {
        int cellCount = cellsWide * cellsHigh;
        long[] mask = new long[(cellCount + Long.SIZE - 1) / Long.SIZE];
        for (int cell = 0; cell < cellCount; cell++) {
            if ((cell + maskVariant) % 5 != 0) {
                mask[cell >>> 6] |= 1L << (cell & 63);
            }
        }
        return new Lake(70 + maskVariant, 4, spacing, cellMinX, cellMinZ,
                cellsWide, cellsHigh, mask);
    }

    private static Lake fullLake(int cellMinX, int cellMinZ) {
        return new Lake(70, 4, 8, cellMinX, cellMinZ, 4, 4, new long[]{-1L});
    }
}
