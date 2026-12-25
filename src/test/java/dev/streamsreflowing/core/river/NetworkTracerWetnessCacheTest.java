package dev.streamsreflowing.core.river;

import dev.streamsreflowing.core.ColumnCache;
import dev.streamsreflowing.core.ColumnKey;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.grid.LowResGrid;
import dev.streamsreflowing.core.math.Hashing;
import dev.streamsreflowing.core.plate.PlateDomain;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.plate.PlateLattice;
import dev.streamsreflowing.core.terrain.WetnessSampler;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NetworkTracerWetnessCacheTest {
    private static final Method WETNESS_GATE = wetnessGate();
    private static final long SEED = -712348901L;

    @Test void aProductionWetnessRowUsesBoundedProbeWork() throws Exception {
        var config = StreamsConfig.defaults(64, 1, 4096, 0, 0);
        var domain = new PlateDomain(new PlateLattice(SEED, 4096, 0), new PlateKey(-1, 0));
        var grid = new LowResGrid(domain, (x, z) -> 90, config);
        var cache = new ColumnCache();
        int row = grid.nz / 2;
        for (int x = 0; x < grid.nx; x++) {
            gate(grid.idx(x, row), grid, (wx, y, wz) -> 0.5, cache);
        }
        long probes = successfulLookupProbes(cache);
        System.out.printf("WETNESS_ROW uniqueCells=%d successfulLookupProbes=%d%n", cache.size(), probes);
        assertEquals(grid.nx, cache.size());
        assertTrue(probes <= 4L * cache.size(), "同 z 行不应形成贯穿整行的线性探测簇");
    }

    @Test void boundariesAndTraversalOrdersPreserveEveryDecisionAndSample() throws Exception {
        var config = StreamsConfig.defaults(8, 1, 256, 0, 0);
        var domain = new PlateDomain(new PlateLattice(SEED, 256, 0), new PlateKey(0, 0));
        var grid = new LowResGrid(domain, (x, z) -> 80 + x * 0.01 - z * 0.02, config);
        var indices = new ArrayList<Integer>();
        for (int index = 0; index < grid.nx * grid.nz; index++) indices.add(index);
        for (int order = 0; order < 3; order++) {
            if (order == 1) Collections.reverse(indices);
            if (order == 2) Collections.shuffle(indices, new Random(SEED));
            var actualSamples = new ArrayList<Sample>();
            var referenceSamples = new ArrayList<Sample>();
            var actualSampler = sampler(actualSamples);
            var referenceSampler = sampler(referenceSamples);
            var reference = new HashMap<Long, Double>();
            var cache = new ColumnCache(16);
            for (int pass = 0; pass < 2; pass++) {
                for (int index : indices) {
                    int x = grid.worldX(grid.gi(index));
                    int z = grid.worldZ(grid.gj(index));
                    long rawKey = ColumnKey.pack(Math.floorDiv(x, 64), Math.floorDiv(z, 64));
                    double wetness = reference.getOrDefault(rawKey, Double.NaN);
                    if (Double.isNaN(wetness)) {
                        wetness = referenceSampler.wetness(x, (int) grid.height(index), z);
                        reference.put(rawKey, wetness);
                    }
                    double probability = Math.max(0.02, Math.min(1.0, (wetness - 0.2) / (0.7 - 0.2)));
                    boolean expected = Hashing.unit(SEED, index, 71L) >= probability;
                    assertEquals(expected, gate(index, grid, actualSampler, cache),
                            "order=" + order + ", pass=" + pass + ", x=" + x + ", z=" + z);
                }
            }
            assertEquals(reference.size(), cache.size());
            assertEquals(referenceSamples, actualSamples, "采样坐标、顺序和浮点位保持一致");
            System.out.printf("WETNESS_ORDER order=%d decisions=%d uniqueCells=%d samples=%d%n",
                    order, 2 * indices.size(), cache.size(), actualSamples.size());
        }
    }

    @Test void adjacentSigned64BoundariesReuseOnlyTheirOwnCell() throws Exception {
        var config = StreamsConfig.defaults(1, 1, 256, 0, 0);
        var domain = new PlateDomain(new PlateLattice(SEED, 256, 0), new PlateKey(0, 0));
        var grid = new LowResGrid(domain, (x, z) -> 90, config);
        var cache = new ColumnCache(16);
        var sampledCells = new HashMap<Long, Integer>();
        WetnessSampler sampler = (x, y, z) -> {
            long cell = ColumnKey.pack(Math.floorDiv(x, 64), Math.floorDiv(z, 64));
            sampledCells.merge(cell, 1, Integer::sum);
            return 0.35;
        };
        int[] coordinates = {-65, -64, -63, -1, 0, 1, 63, 64, 65};
        for (int pass = 0; pass < 2; pass++) {
            for (int x : coordinates) {
                for (int z : coordinates) {
                    int index = grid.idx(x - grid.originX, z - grid.originZ);
                    boolean expected = Hashing.unit(SEED, index, 71L) >= (0.35 - 0.2) / (0.7 - 0.2);
                    assertEquals(expected, gate(index, grid, sampler, cache));
                }
            }
        }
        assertEquals(16, cache.size());
        assertEquals(16, sampledCells.size());
        assertTrue(sampledCells.values().stream().allMatch(count -> count == 1));
    }

    @Test void mixedKeysPreserveRawValueBitsThroughCollisionsReplacementAndGrowth() {
        var cache = new ColumnCache(16);
        var expected = new HashMap<Long, Long>();
        for (int coordinate = -32768; expected.size() < 2048; coordinate++) {
            long key = ColumnKey.of(coordinate, -coordinate - 1);
            if ((key & 31) != 0) continue;
            double value = Double.longBitsToDouble(0x7ff8000000000001L + expected.size());
            expected.put(key, Double.doubleToRawLongBits(value));
            cache.put(key, value);
        }
        for (var entry : expected.entrySet()) {
            assertEquals(entry.getValue().longValue(),
                    Double.doubleToRawLongBits(cache.get(entry.getKey(), 0)));
            double replacement = (entry.getValue() & 1) == 0 ? -0.0 : Double.NEGATIVE_INFINITY;
            cache.put(entry.getKey(), replacement);
            entry.setValue(Double.doubleToRawLongBits(replacement));
        }
        assertEquals(2048, cache.size());
        for (var entry : expected.entrySet()) {
            assertEquals(entry.getValue().longValue(),
                    Double.doubleToRawLongBits(cache.get(entry.getKey(), 0)));
        }
        assertEquals(0x8000000000000000L,
                Double.doubleToRawLongBits(cache.get(ColumnKey.of(Integer.MIN_VALUE, Integer.MAX_VALUE), -0.0)));
    }

    private static WetnessSampler sampler(List<Sample> samples) {
        return (x, y, z) -> {
            int cellX = Math.floorDiv(x, 64);
            int cellZ = Math.floorDiv(z, 64);
            double value = switch (Math.floorMod(cellX * 3 + cellZ, 8)) {
                case 0 -> Double.NaN;
                case 1 -> -0.0;
                case 2 -> 0.0;
                case 3 -> Double.NEGATIVE_INFINITY;
                case 4 -> Double.POSITIVE_INFINITY;
                default -> Hashing.unit(SEED, x, y, z);
            };
            samples.add(new Sample(x, y, z, Double.doubleToRawLongBits(value)));
            return value;
        };
    }

    private static boolean gate(int index, LowResGrid grid, WetnessSampler sampler, ColumnCache cache)
            throws Exception {
        return (boolean) WETNESS_GATE.invoke(null, index, grid, sampler, cache, 0.2, 0.7, 0.02, SEED);
    }

    private static Method wetnessGate() {
        try {
            var method = NetworkTracer.class.getDeclaredMethod("a", int.class, LowResGrid.class,
                    WetnessSampler.class, ColumnCache.class, double.class, double.class, double.class, long.class);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    private static long successfulLookupProbes(ColumnCache cache) throws Exception {
        var keysField = ColumnCache.class.getDeclaredField("a");
        var usedField = ColumnCache.class.getDeclaredField("c");
        keysField.setAccessible(true);
        usedField.setAccessible(true);
        long[] keys = (long[]) keysField.get(cache);
        boolean[] used = (boolean[]) usedField.get(cache);
        long probes = 0;
        for (int slot = 0; slot < keys.length; slot++) {
            if (used[slot]) probes += 1 + ((slot - (int) keys[slot]) & (keys.length - 1));
        }
        return probes;
    }

    private record Sample(int x, int y, int z, long bits) {}
}
