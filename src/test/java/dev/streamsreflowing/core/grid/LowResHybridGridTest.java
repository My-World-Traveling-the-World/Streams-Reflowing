package dev.streamsreflowing.core.grid;

import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.plate.PlateDomain;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.plate.PlateLattice;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LowResHybridGridTest {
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
