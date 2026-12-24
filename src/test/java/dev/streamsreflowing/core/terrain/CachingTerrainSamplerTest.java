package dev.streamsreflowing.core.terrain;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** 验证并发缺样只计算一次，并保留四种查询、失败重试和哨兵的不同契约。 */
class CachingTerrainSamplerTest {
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

    private static void await(CountDownLatch release) {
        try {
            if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("测试未释放采样线程");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }
}
