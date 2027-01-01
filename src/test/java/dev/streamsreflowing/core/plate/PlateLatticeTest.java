package dev.streamsreflowing.core.plate;

import java.util.ArrayList;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PlateLatticeTest {
    @Test void neighborOrderIncludesTiesAndHeldResultsSurviveOtherLookups() {
        var lattice = new PlateLattice(41, 1024, 0);
        var held = lattice.platesWithin(0, 0, 0);
        assertEquals(new PlateKey(-1, -1), lattice.plateAt(0, 0));
        lattice.platesWithin(-4097.5, 3072, 4096);
        assertArrayEquals(new PlateKey[]{new PlateKey(-1, -1), new PlateKey(0, -1),
                new PlateKey(-1, 0), new PlateKey(0, 0)}, held);
    }

    @Test void neighborSelectionMatchesDirectDistancesOnBothSidesOfGridEdges() {
        var lattice = new PlateLattice(935, 1024, .45);
        for (int x = -4096; x <= 4096; x += 128) {
            for (double z : new double[]{-1024.5, -1024, -.5, 0, .5, 1023.5, 1024}) {
                int cx = Math.floorDiv(x, 1024);
                int cz = (int) Math.floor(z / 1024);
                var neighbors = new ArrayList<PlateKey>();
                var distances = new double[9];
                for (int j = cz - 1; j <= cz + 1; j++) {
                    for (int i = cx - 1; i <= cx + 1; i++) {
                        double dx = lattice.seedX(i, j) - x;
                        double dz = lattice.seedZ(i, j) - z;
                        distances[neighbors.size()] = Math.sqrt(dx * dx + dz * dz);
                        neighbors.add(new PlateKey(i, j));
                    }
                }
                double min = Arrays.stream(distances).min().orElseThrow();
                for (int radius : new int[]{0, 12, 50, 1024, 4096}) {
                    var expected = new ArrayList<PlateKey>();
                    for (int i = 0; i < 9; i++) {
                        if (distances[i] <= min + radius * 2) expected.add(neighbors.get(i));
                    }
                    assertEquals(expected, Arrays.asList(lattice.platesWithin(x, z, radius)));
                }
            }
        }
    }
}
