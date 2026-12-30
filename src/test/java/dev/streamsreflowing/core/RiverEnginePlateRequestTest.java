package dev.streamsreflowing.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.streamsreflowing.compat.streamscontrol.StreamsSamplerModeController;
import dev.streamsreflowing.core.cache.NetworkStore;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.plate.PlateSource;
import dev.streamsreflowing.core.river.NetworkTracer;
import dev.streamsreflowing.core.river.RiverNetwork;
import dev.streamsreflowing.core.terrain.CachingTerrainSampler;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RiverEnginePlateRequestTest {
    @Test void structureSurveyNeverStartsOrWaitsForUnpublishedNeighborPlates() {
        var key = new PlateKey(-7, 1);
        var queued = new PlateKey(-8, 2);
        var ready = new PlateKey(0, 0);
        var network = NetworkTracer.assemble(key, List.of(), List.of(), StreamsConfig.defaults());
        for (boolean connect : new boolean[]{false, true}) {
            var builds = new AtomicInteger();
            var queue = new ArrayDeque<Runnable>();
            try (var plates = new RiverPlateNetworks(connect, (plate, request) -> {
                builds.incrementAndGet();
                return network;
            }, (plate, bases) -> bases.apply(plate))) {
                plates.networkFor(ready);
                var waiting = plates.request(queued, queue::add, PlateSource.CHUNK_STEP);
                assertTrue(plates.testPublished(() -> plates.networkFor(ready) == network));
                assertFalse(plates.testPublished(() -> plates.networkFor(queued) == network));
                assertFalse(plates.testPublished(() -> plates.baseFor(key) == network));
                assertFalse(plates.testPublished(() -> {
                    assertFalse(plates.testPublished(() -> plates.networkFor(key) == network));
                    return plates.networkFor(key) == network;
                }));
                assertEquals(1, builds.get());
                assertFalse(waiting.isDone());
                assertThrows(IllegalStateException.class, () -> plates.testPublished(() -> {
                    throw new IllegalStateException("试摆失败");
                }));
                assertSame(network, plates.networkFor(key));
                queue.remove().run();
                waiting.join();
                assertEquals(3, builds.get());
            }
        }
    }

    @Test void planPrewarmRepublishesEvictedLocalNetworksAndReleasesQueuedDemand() {
        var key = new PlateKey(-7, 1);
        var network = NetworkTracer.assemble(key, List.of(), List.of(), StreamsConfig.defaults());
        for (boolean connect : new boolean[]{false, true}) {
            var builds = new AtomicInteger();
            try (var plates = new RiverPlateNetworks(connect, (plate, request) -> {
                if (key.equals(plate)) builds.incrementAndGet();
                return network;
            }, (plate, bases) -> bases.apply(plate))) {
                assertEquals(PlateSource.Result.BUILT, plates.prepare(key, PlateSource.PLAN_API));
                // 排队入口不写调用线程的目标板槽位，模拟其他线程扩区挤掉共享缓存。
                int capacity = StreamsSamplerModeController.desiredPlateCacheCapacity();
                for (int i = 0; i < capacity; i++) {
                    plates.request(new PlateKey(i, 1), Runnable::run, PlateSource.CHUNK_STEP).join();
                }
                assertFalse(plates.isReady(key));
                var queue = new ArrayDeque<Runnable>();
                var waiting = plates.request(key, queue::add, PlateSource.CHUNK_STEP);
                assertFalse(waiting.isDone());
                assertEquals(PlateSource.Result.SHARED, plates.prepare(key, PlateSource.PLAN_API));
                assertTrue(plates.isReady(key), "API 预热成功时其他线程也应能读到该板");
                assertSame(network, plates.peek(key));
                assertTrue(waiting.isDone());
                waiting.join();
                queue.remove().run();
                assertEquals(1, builds.get(), "已完成的本地河网可以重新发布，无需再建");
            }
        }
    }

    @Test void startupListenerKeepsOceanPrechecksWithoutDispatchingHeightTasks() {
        var config = StreamsConfig.defaults(24, 1, 512, 48, 0);
        var checked = new AtomicInteger();
        var source = new TerrainSampler() {
            @Override public double height(int x, int z) { return fail("海洋列无需补算"); }
            @Override public double knownGridHeight(int x, int z) {
                checked.incrementAndGet();
                return OCEAN_SKIP_HEIGHT;
            }
        };
        var cache = new CachingTerrainSampler(source, 262144, TerrainSampler.OCEAN_SKIP_HEIGHT);
        var engine = new RiverEngine(19, config, cache);
        var skipped = new AtomicInteger();
        engine.setBuildListener((key, real, ocean, elapsed, segments) -> {
            assertEquals(0, real);
            assertEquals(0, segments);
            skipped.set(ocean);
        });
        try {
            var key = new PlateKey(-2, 3);
            assertEquals(PlateSource.Result.BUILT, engine.preparePlate(key, PlateSource.STARTUP));
            assertTrue(checked.get() > 0);
            assertEquals(checked.get(), skipped.get());
            assertEquals(0, cache.stats().computations());
        } finally {
            engine.close();
        }
    }

    @Test void queuedDemandYieldsAttributionToTheActualOwnerAndDiskHitsSkipBuilds() {
        var key = new PlateKey(-7, 1);
        var stored = new PlateKey(-7, 2);
        var network = NetworkTracer.assemble(key, List.of(), List.of(), StreamsConfig.defaults());
        var owners = new java.util.ArrayList<PlateSource>();
        var queue = new ArrayDeque<Runnable>();
        try (var plates = new RiverPlateNetworks(false, (plate, request) -> {
            assertEquals(key, request.target);
            assertEquals(key, plate);
            owners.add(request.source);
            return network;
        }, (plate, bases) -> fail("未开启连接网"))) {
            plates.setStore(new NetworkStore() {
                @Override public RiverNetwork load(PlateKey plate) { return plate.equals(stored) ? network : null; }
                @Override public void save(PlateKey plate, RiverNetwork value) { assertEquals(key, plate); }
            });
            var demand = plates.request(key, queue::add, PlateSource.STRUCTURE);
            assertEquals(PlateSource.Result.BUILT, plates.prepare(key, PlateSource.STARTUP));
            demand.join();
            queue.remove().run();
            assertEquals(PlateSource.Result.SHARED, plates.prepare(key, PlateSource.PLAN_API));
            assertEquals(PlateSource.Result.RESTORED, plates.prepare(stored, PlateSource.RUNTIME));
            assertEquals(List.of(PlateSource.STARTUP), owners);
        }
    }

    @Test void fiveColdRequestsKeepTheirOwnSourceOnOneExecutorIncludingRetryAndNeighbors() {
        var keys = List.of(new PlateKey(-8, 1), new PlateKey(-7, 1), new PlateKey(-7, 3),
                new PlateKey(-7, 0), new PlateKey(-7, 2));
        var sources = List.of(PlateSource.CHUNK_STEP, PlateSource.FLOW_GRID, PlateSource.STRUCTURE,
                PlateSource.NEIGHBOR, PlateSource.LOOKAHEAD);
        var owners = new java.util.ArrayList<PlateSource>();
        var queue = new ArrayDeque<Runnable>();
        var attempts = new AtomicInteger();
        try (var plates = new RiverPlateNetworks(true, (plate, request) -> {
            assertEquals(request.target.cx(), plate.cx());
            assertEquals(request.target.cz() + 10, plate.cz());
            if (attempts.incrementAndGet() == 1) throw new IllegalStateException("首次失败");
            owners.add(request.source);
            return NetworkTracer.assemble(plate, List.of(), List.of(), StreamsConfig.defaults());
        }, (target, bases) -> bases.apply(new PlateKey(target.cx(), target.cz() + 10)))) {
            for (int i = 0; i < 3; i++) {
                var source = sources.get(i);
                var key = keys.get(i);
                assertEquals(PlateSource.Kind.DEMAND, source.kind());
                var demand = plates.request(key, queue::add, source);
                var duplicate = plates.request(key, queue::add, PlateSource.DIRECT);
                assertEquals(1, queue.size());
                queue.remove().run();
                demand.join();
                duplicate.join();
            }
            for (int i = 3; i < 5; i++) {
                assertEquals(PlateSource.Kind.PREFETCH, sources.get(i).kind());
                assertEquals(PlateSource.Result.BUILT, plates.prepare(keys.get(i), sources.get(i)));
            }
            assertEquals(6, attempts.get());
            assertEquals(sources, owners);
        }
    }

    @Test void deferringSpeculativeWorkCannotBlockActualPlateDemand() {
        var config = StreamsConfig.defaults();
        var engine = new RiverEngine(41, config, (x, z) -> fail("磁盘已有河网，不应采样地形"));
        var key = engine.plateAt(200, -900);
        var network = NetworkTracer.assemble(key, List.of(), List.of(), config);
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey found) { return network; }
            @Override public void save(PlateKey found, RiverNetwork value) { fail("不应重新保存"); }
        });
        engine.setSpeculativePrefetchPermit(() -> false);
        assertFalse(engine.speculativePrefetchAllowed());
        assertSame(network, engine.networkFor(key));
        var requested = engine.whenPlatesReady(new dev.streamsreflowing.core.plate.PlateKey[]{key}, Runnable::run);
        requested.join();
        assertTrue(engine.isPlateCached(key));
        engine.close();
        assertFalse(engine.speculativePrefetchAllowed());
    }
    @Test void asyncDemandUsesSameDiskNetworkAndRetriesAnInFlightLoad() {
        var config = StreamsConfig.defaults();
        var engine = new RiverEngine(41, config, (x, z) -> fail("命中落盘河网后不该再采高"));
        var key = engine.plateAt(200, -900);
        var network = NetworkTracer.assemble(key, List.of(), List.of(), config);
        var loads = new AtomicInteger();
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey found) {
                assertEquals(key, found);
                if (loads.incrementAndGet() == 1) throw new IllegalStateException("模拟第一次读取失败");
                return network;
            }
            @Override public void save(PlateKey key, RiverNetwork network) { fail("恢复命中不应写回"); }
        });
        try {
            // 选板中心的查询点，使夹具只有一个明确的生产认领键。
            var query = plateInterior(engine, key);
            var queue = new ArrayDeque<Runnable>();
            var first = engine.whenPlatesReadyNear(query[0], query[1], 0, queue::add);
            var second = engine.whenPlatesReadyNear(query[0], query[1], 0, queue::add);
            assertEquals(1, queue.size());
            assertFalse(first.isDone());
            queue.remove().run();
            first.join();
            second.join();
            assertTrue(engine.isPlateReady(key));
            assertSame(network, engine.networkFor(key));
            assertEquals(2, loads.get());
        } finally {
            engine.close();
        }
        assertThrows(java.util.concurrent.CancellationException.class, () -> engine.networkFor(key),
                "已关闭世界不能从上一把线程内缓存读回河网");
    }

    @Test void closingEngineCompletesWaitingChunksWithoutRunningTheirQueue() {
        var engine = new RiverEngine(41, StreamsConfig.defaults(), (x, z) -> fail("关服前并未执行建板"));
        var queue = new ArrayDeque<Runnable>();
        var waiting = engine.whenPlatesReadyNear(200, -900, 48, queue::add);
        assertFalse(queue.isEmpty());
        engine.close();
        assertInstanceOf(java.util.concurrent.CancellationException.class,
                assertThrows(CompletionException.class, waiting::join).getCause());
        queue.forEach(Runnable::run);
        assertEquals(0, engine.cachedPlateCount());
    }

    @Test void oneFailedPlateEndsChunkWaitEvenIfOtherPlateHasNotRun() {
        var attempts = new AtomicInteger();
        var failure = new IllegalStateException("这块板无法构建");
        var engine = new RiverEngine(41, StreamsConfig.defaults(), (x, z) -> {
            throw new AssertionError("应先尝试从磁盘恢复");
        });
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey key) {
                attempts.incrementAndGet();
                throw failure;
            }
            @Override public void save(PlateKey key, RiverNetwork network) { fail("失败后不应写回"); }
        });
        try {
            var queue = new ArrayDeque<Runnable>();
            var waiting = engine.whenPlatesReadyNear(0, 0, 1800, queue::add);
            assertTrue(queue.size() > 1, "夹具须覆盖多个板块");
            assertFalse(waiting.isDone());
            queue.remove().run();
            assertFalse(queue.isEmpty(), "其它板块还没开工");
            assertTrue(waiting.isCompletedExceptionally(), "不能继续等待未运行的板块");
            assertSame(failure, assertThrows(CompletionException.class, waiting::join).getCause());
            assertEquals(2, attempts.get());
        } finally {
            engine.close();
        }
    }

    @Test void sharedNeighborhoodWaitsForEveryColdKeyAndDoesNotQueueWarmKeys() {
        var config = StreamsConfig.defaults();
        var engine = new RiverEngine(41, config, (x, z) -> fail("夹具内的板块都从存储恢复"));
        var loaded = new java.util.ArrayList<PlateKey>();
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey key) {
                loaded.add(key);
                return NetworkTracer.assemble(key, List.of(), List.of(), config);
            }
            @Override public void save(PlateKey key, RiverNetwork network) { fail("恢复命中不应写回"); }
        });
        try {
            var keys = engine.platesNear(200, -900, 1800);
            assertTrue(keys.length > 1, "夹具必须跨板边界");
            assertFalse(engine.platesReady(keys));
            var queue = new ArrayDeque<Runnable>();
            var waiting = engine.whenPlatesReady(keys, queue::add);
            assertEquals(keys.length, queue.size(), "每个缺板都必须排入且只排一次");
            queue.remove().run();
            assertFalse(waiting.isDone(), "只完成一块不能放行区块");
            assertFalse(engine.platesReady(keys));
            queue.forEach(Runnable::run);
            waiting.join();
            assertEquals(List.of(keys), loaded, "须按原顺序完成同一组邻板");
            assertTrue(engine.platesReady(keys));
            engine.whenPlatesReady(keys, ignored -> fail("热板不再排队")).join();
            assertEquals(keys.length, loaded.size());
        } finally {
            engine.close();
        }
    }

    private static int[] plateInterior(RiverEngine engine, PlateKey key) {
        for (int x = 120; x < 500; x += 32) {
            for (int z = -1024; z < -560; z += 32) {
                if (java.util.Arrays.equals(new PlateKey[]{key}, engine.platesNear(x, z, 0))) return new int[]{x, z};
            }
        }
        throw new AssertionError("夹具没有找到所选板块的内部查询点");
    }
}
