package dev.streamsreflowing.core.grid;

import dev.streamsreflowing.core.ColumnKey;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.plate.PlateDomain;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.plate.PlateLattice;
import dev.streamsreflowing.core.terrain.CachingTerrainSampler;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import java.util.HashSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LowResHybridGridTest {
    @Test void coldAndWarmCoarseColumnsKeepOriginalWeightsAcrossZeroAndNegativeOrigins() {
        var domain = new PlateDomain(new PlateLattice(97, 512, 0.45), new PlateKey(-1, 0));
        for (int step : new int[]{37, 48}) {
            var config = StreamsConfig.defaults(24, 1, 512, step, 0);
            var checked = new HashSet<Long>();
            var sampled = ConcurrentHashMap.<Long>newKeySet();
            TerrainSampler terrain = new TerrainSampler() {
                @Override public double height(int x, int z) {
                    return fail("已预查的角点不应重复判海");
                }

                @Override public double knownGridHeight(int x, int z) {
                    assertTrue(checked.add(ColumnKey.pack(x, z)), "相邻格共用的角点只检查一次");
                    return ocean(x, z) ? OCEAN_SKIP_HEIGHT : Double.NaN;
                }

                @Override public double sampleGridHeight(int x, int z) {
                    assertFalse(ocean(x, z));
                    assertTrue(sampled.add(ColumnKey.pack(x, z)), "每个陆地角点只采一次");
                    return referenceHeight(x, z);
                }
            };
            var cache = new CachingTerrainSampler(terrain, 262144, TerrainSampler.OCEAN_SKIP_HEIGHT);
            var cold = new LowResGrid(domain, cache, config);
            assertEquals(checked.size(), cold.oceanColumns() + cold.sampledColumns());
            assertTrue(cold.oceanColumns() > 0 && cold.sampledColumns() > 0);
            assertEquals(sampled.size(), cold.sampledColumns());
            assertEquals(0, cold.cachedColumns());
            checked.clear();
            var warm = new LowResGrid(domain, cache, config);
            assertEquals(cold.oceanColumns(), checked.size(), "海洋哨兵仍须按次确认");
            assertEquals(cold.sampledColumns(), warm.cachedColumns());
            assertEquals(0, warm.sampledColumns());
            assertEquals(0, warm.queueMillis());
            assertEquals(0, warm.runMillis());
            for (int cell = 0; cell < cold.size(); cell++) {
                int x = cold.worldX(cold.gi(cell)), z = cold.worldZ(cold.gj(cell));
                assertEquals(domain.contains(x, z), cold.inDomain(cell));
                assertEquals(cold.inDomain(cell), warm.inDomain(cell));
                // 旧公式按世界坐标向下取整。实际板起点一般没有和采样步长对齐。
                int left = Math.floorDiv(x, step) * step, top = Math.floorDiv(z, step) * step;
                double fx = (double) (x - left) / step, fz = (double) (z - top) / step;
                double row0 = referenceHeight(left, top);
                row0 += (referenceHeight(left + step, top) - row0) * fx;
                double row1 = referenceHeight(left, top + step);
                row1 += (referenceHeight(left + step, top + step) - row1) * fx;
                double expected = cold.inDomain(cell) ? row0 + (row1 - row0) * fz : 0;
                assertEquals(expected, cold.height(cell));
                assertEquals(expected, warm.height(cell));
            }
        }
    }

    private static boolean ocean(int x, int z) { return Math.floorMod(x + z, 7) < 3; }
    private static double referenceHeight(int x, int z) {
        return ocean(x, z) ? TerrainSampler.OCEAN_SKIP_HEIGHT : plane(x, z);
    }

    @Test void exactAnchorsSurviveBiasedEstimatesAndInteriorStillInterpolates() {
        // 同一平面给估计器加偏差。保留真实锚点后，精确采样与插值产物应逐列一致。
        var config = StreamsConfig.defaults(8, 1, 192, 16, 0);
        var domain = new PlateDomain(new PlateLattice(17, 192, 0), new PlateKey(-1, 1));
        var exactCalls = new AtomicInteger();
        var estimatedCalls = new AtomicInteger();
        TerrainSampler hybrid = new TerrainSampler() {
            @Override public boolean useHybridGridFill() { return true; }
            @Override public double height(int x, int z) { exactCalls.incrementAndGet(); return plane(x, z); }
            @Override public double estimate(int x, int z) { estimatedCalls.incrementAndGet(); return plane(x, z) + 24; }
        };
        var expected = new LowResGrid(domain, LowResHybridGridTest::plane, config);
        var result = new LowResGrid(domain, hybrid, config);
        int checked = 0;
        for (int i = 0; i < expected.size(); i++) {
            if (!expected.inDomain(i)) continue;
            assertEquals(expected.height(i), result.height(i), 1e-9, "列索引 " + i);
            checked++;
        }
        assertTrue(checked > 100, "夹具必须确实覆盖板块内部");
        assertTrue(exactCalls.get() > 0 && exactCalls.get() < estimatedCalls.get(),
                "混合采样应读到精确锚点，并在内部实际省掉精采");
    }

    private static double plane(int x, int z) { return 150 + x * 0.03125 + z * 0.0625; }
}
