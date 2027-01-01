package dev.streamsreflowing.core.terrain;

import static org.junit.jupiter.api.Assertions.*;

import dev.streamsreflowing.core.ColumnKey;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** 验证并发缺样只计算一次，并保留四种查询、失败重试和哨兵的不同契约。 */
class CachingTerrainSamplerTest {
    @Test void delayedGridMissSharesNormalHeightAndReleasesFailedClaims() {
        var calls = new AtomicInteger();
        var sampler = new CachingTerrainSampler((x, z) -> {
            if (calls.incrementAndGet() == 1) throw new IllegalStateException("本次精采失败");
            return 0;
        }, 8);
        assertTrue(Double.isNaN(sampler.knownGridHeight(3, -8)));
        assertThrows(IllegalStateException.class, () -> sampler.sampleGridHeight(3, -8));
        assertTrue(Double.isNaN(sampler.knownGridHeight(3, -8)));
        // 角点尚未领工，邻板先在同一位置完成了普通取高。
        assertEquals(0, sampler.height(3, -8));
        assertEquals(0, sampler.sampleGridHeight(3, -8));
        assertEquals(0, sampler.knownGridHeight(3, -8));
        assertEquals(2, calls.get());
        assertEquals(2, sampler.hits());
    }

    @Test void concurrentMissesShareOneActualComputation() throws Exception {
        int workers = 8;
        var ready = new CountDownLatch(workers);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var sampler = new CachingTerrainSampler((x, z) -> {
            calls.incrementAndGet();
            await(release);
            return 72.5;
        }, 16);
        try (var pool = Executors.newFixedThreadPool(workers)) {
            var results = new ArrayList<Future<Double>>();
            for (int index = 0; index < workers; index++) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    return sampler.height(37, -19);
                }));
            }
            try {
                assertTrue(ready.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (sampler.stats().sharedWaits() < workers - 1 && System.nanoTime() < deadline) {
                    Thread.yield();
                }
                assertEquals(workers - 1, sampler.stats().sharedWaits());
            } finally {
                release.countDown();
            }
            for (var result : results) assertEquals(72.5, result.get(5, TimeUnit.SECONDS));
        }
        assertEquals(1, calls.get());
        assertEquals(1, sampler.stats().computations());
        assertEquals(1, sampler.misses());
        assertEquals(0, sampler.hits(), "等待中结果须另计，不能冒充命中已完成缓存");
        assertEquals(72.5, sampler.height(37, -19));
        assertEquals(1, sampler.hits());
    }

    @Test void differentHeightQueriesKeepIndependentValues() {
        var sampler = new CachingTerrainSampler(new TerrainSampler() {
            @Override public double height(int x, int z) { return 10; }
            @Override public double surfaceHeight(int x, int z) { return 20; }
            @Override public double groundHeight(int x, int z) { return 30; }
            @Override public double groundHeightExact(int x, int z) { return 40; }
        }, 4);
        for (int attempt = 0; attempt < 2; attempt++) {
            assertEquals(10, sampler.height(1, 2));
            assertEquals(20, sampler.surfaceHeight(1, 2));
            assertEquals(30, sampler.groundHeight(1, 2));
            assertEquals(40, sampler.groundHeightExact(1, 2));
        }
        assertEquals(4, sampler.stats().computations());
        assertEquals(4, sampler.hits());
    }

    @Test void failureReleasesTheClaimAndAllowsRetry() {
        var calls = new AtomicInteger();
        var failure = new IllegalStateException("模拟列采样失败");
        var sampler = new CachingTerrainSampler((x, z) -> {
            if (calls.incrementAndGet() == 1) throw failure;
            return 90;
        }, 8);
        assertSame(failure, assertThrows(IllegalStateException.class, () -> sampler.height(1, 2)));
        assertEquals(90, sampler.height(1, 2));
        assertEquals(90, sampler.height(1, 2));
        assertEquals(2, calls.get());
        assertEquals(1, sampler.hits());
    }

    @Test void oceanSentinelRemainsUncachedExceptForSurfaceQueries() {
        var sampler = new CachingTerrainSampler((x, z) -> -1000, 8, -1000);
        for (int attempt = 0; attempt < 2; attempt++) {
            assertEquals(-1000, sampler.height(0, 0));
            assertEquals(-1000, sampler.groundHeight(0, 0));
            assertEquals(-1000, sampler.groundHeightExact(0, 0));
            assertEquals(-1000, sampler.surfaceHeight(0, 0));
        }
        assertEquals(7, sampler.stats().computations());
        assertEquals(1, sampler.misses());
        assertEquals(1, sampler.hits());
    }

    @Test void evictedColumnsCanBeComputedAgain() {
        var sampler = new CachingTerrainSampler((x, z) -> x + z, 1);
        assertEquals(3, sampler.height(1, 2));
        assertEquals(7, sampler.height(3, 4));
        assertEquals(3, sampler.height(1, 2));
        assertEquals(3, sampler.stats().computations());
        assertEquals(0, sampler.hits());
    }

    @Test void collisionsRetainFifoOrderAndTheOriginalHeightBits() {
        var keys = new ArrayList<Integer>();
        for (int x = -200; keys.size() < 7; x++) {
            if ((ColumnKey.of(x, 6) & 3L) == 0) keys.add(x);
        }
        var sampler = new CachingTerrainSampler((x, z) -> x == keys.get(1) ? -0.0
                : x == keys.get(2) ? Double.NaN : x, 5);
        for (int i = 0; i < 5; i++) sampler.height(keys.get(i), 6);
        assertEquals(keys.getFirst().doubleValue(), sampler.height(keys.getFirst(), 6));
        sampler.height(keys.get(5), 6);
        assertTrue(Double.isNaN(sampler.knownGridHeight(keys.getFirst(), 6)));
        assertEquals(-0.0, sampler.height(keys.get(1), 6));
        assertTrue(Double.isNaN(sampler.height(keys.get(2), 6)));
        sampler.height(keys.get(6), 6);
        assertTrue(Double.isNaN(sampler.knownGridHeight(keys.get(1), 6)));
        assertEquals(7, sampler.stats().computations());
        var disabled = new CachingTerrainSampler((x, z) -> 63, 0);
        assertEquals(63, disabled.height(0, 0));
        assertEquals(63, disabled.height(0, 0));
        assertEquals(2, disabled.stats().computations());
    }

    @Test void concurrentEvictionNeverReturnsAnotherColumnsValue() throws Exception {
        var sampler = new CachingTerrainSampler((x, z) -> x * 65536.0 + z, 19);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(6)) {
            var workers = new ArrayList<Future<?>>();
            for (int i = 0; i < 6; i++) {
                int offset = i * 7;
                workers.add(pool.submit(() -> {
                    await(start);
                    for (int j = 0; j < 4000; j++) {
                        int x = (offset + j) % 61 - 30;
                        int z = x * 3;
                        assertEquals(x * 65536.0 + z, sampler.height(x, z));
                    }
                }));
            }
            start.countDown();
            for (var worker : workers) worker.get(10, TimeUnit.SECONDS);
        }
        int retained = 0;
        for (int x = -30; x <= 30; x++) {
            if (!Double.isNaN(sampler.knownGridHeight(x, x * 3))) retained++;
        }
        assertEquals(19, retained);
    }

    @Test void declaredAliasesShareOnlyTheProvenQueries() {
        for (var sharing : TerrainSampler.HeightQuerySharing.values()) {
            var calls = new AtomicInteger();
            var sampler = new CachingTerrainSampler(new TerrainSampler() {
                @Override public double height(int x, int z) { calls.incrementAndGet(); return 70; }
                @Override public HeightQuerySharing heightQuerySharing() { return sharing; }
            }, 8);
            for (int attempt = 0; attempt < 2; attempt++) {
                assertEquals(70, sampler.height(-7, 91));
                assertEquals(70, sampler.groundHeight(-7, 91));
                assertEquals(70, sampler.groundHeightExact(-7, 91));
                assertEquals(70, sampler.surfaceHeight(-7, 91));
            }
            int expected = sharing == TerrainSampler.HeightQuerySharing.SEPARATE ? 4
                    : sharing == TerrainSampler.HeightQuerySharing.ALL_GROUND ? 2 : 3;
            assertEquals(expected, calls.get(), sharing.name());
            assertEquals(expected, sampler.stats().computations());
            assertEquals(8 - expected, sampler.hits());
        }
    }

    @Test void productionGradePoliciesDeclareOnlyTheirActualCommonSource() {
        assertEquals(TerrainSampler.HeightQuerySharing.GROUND_EXACT,
                TerrainSampler.HeightQuerySharing.forGradePolicy(0, false));
        assertEquals(TerrainSampler.HeightQuerySharing.SEPARATE,
                TerrainSampler.HeightQuerySharing.forGradePolicy(1, false));
        assertEquals(TerrainSampler.HeightQuerySharing.HEIGHT_GROUND,
                TerrainSampler.HeightQuerySharing.forGradePolicy(2, false));
        assertEquals(TerrainSampler.HeightQuerySharing.HEIGHT_EXACT,
                TerrainSampler.HeightQuerySharing.forGradePolicy(1, true));
        for (int policy : new int[]{0, 2}) {
            assertEquals(TerrainSampler.HeightQuerySharing.ALL_GROUND,
                    TerrainSampler.HeightQuerySharing.forGradePolicy(policy, true));
        }
    }

    private static void await(CountDownLatch release) {
        try {
            if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("测试未释放采样线程");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }
}
