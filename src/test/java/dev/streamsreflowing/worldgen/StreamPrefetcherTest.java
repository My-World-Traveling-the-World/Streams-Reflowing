package dev.streamsreflowing.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.cache.NetworkStore;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.plate.PlateSource;
import dev.streamsreflowing.core.river.NetworkTracer;
import dev.streamsreflowing.core.river.RiverNetwork;
import dev.streamsreflowing.flow.StreamFlowGrid;
import java.util.List;
import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** 水流网格的实际需求不受推测预取许可限制，被动扫描则不能抢先建板。 */
class StreamPrefetcherTest {
    @Test void startupStructurePolicyFollowsTheEngineAcrossWorkersAndLeavesChunkDemandActive() throws Exception {
        var config = StreamsConfig.defaults();
        var engine = new RiverEngine(41, config, (x, z) -> fail("应使用已存河网"));
        var key = new PlateKey(-7, 1);
        var network = NetworkTracer.assemble(key, List.of(), List.of(), config);
        var loads = new AtomicInteger();
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey plate) {
                assertEquals(key, plate);
                loads.incrementAndGet();
                return network;
            }
            @Override public void save(PlateKey plate, RiverNetwork value) { fail("不应重复写入"); }
        });
        try {
            assertFalse(engine.publishedStructuresOnly(false));
            engine.setStartupStructureChecks(true);
            assertTrue(CompletableFuture.supplyAsync(() -> engine.publishedStructuresOnly(false)).get(5, TimeUnit.SECONDS));
            assertEquals(0, loads.get());
            StreamPrefetcher.requestPlates(engine, new PlateKey[]{key}, PlateSource.CHUNK_STEP).get(5, TimeUnit.SECONDS);
            assertEquals(1, loads.get());
            assertTrue(engine.platesReady(new PlateKey[]{key}));
            engine.setStartupStructureChecks(false);
            assertFalse(engine.publishedStructuresOnly(false));
            assertTrue(engine.publishedStructuresOnly(true));
        } finally {
            engine.close();
            StreamPrefetcher.clearPending();
        }
    }

    @Test void repeatedDemandSharesOneQueuedGridOwner() {
        var engine = new RiverEngine(41, StreamsConfig.defaults(),
                (x, z) -> fail("排队期间不应采样"));
        var tasks = new ArrayDeque<Runnable>();
        try {
            for (int request = 0; request < 8; request++) {
                StreamPrefetcher.submitGridBuild(null, engine, null, null, false, 3, 4,
                        true, null, tasks::add);
            }
            assertEquals(1, tasks.size(), "同键急件重复扫描必须共享一个在途任务");
        } finally {
            engine.close();
            StreamPrefetcher.clearPending();
        }
    }

    @Test void mergedFormalEntryNotifiesEveryRequesterAfterTheFinalCacheIsReady() {
        var config = StreamsConfig.defaults();
        var engine = new RiverEngine(41, config, (x, z) -> fail("应加载空河网"));
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey key) {
                return NetworkTracer.assemble(key, List.of(), List.of(), config);
            }
            @Override public void save(PlateKey key, RiverNetwork network) { fail("无需重存"); }
        });
        var tasks = new ArrayDeque<Runnable>();
        var completed = new AtomicInteger();
        try {
            StreamFlowGrid.getOrBuild(null, engine, null, null, false, 3, 4);
            assertNotNull(StreamFlowGrid.peek(3, 4));
            for (int request = 0; request < 8; request++) {
                StreamPrefetcher.submitGridBuild(null, engine, null, null, false, 3, 4,
                        true, () -> {
                            assertNotNull(StreamFlowGrid.peek(3, 4));
                            completed.incrementAndGet();
                        }, tasks::add);
            }
            assertEquals(1, tasks.size());
            tasks.remove().run();
            assertEquals(8, completed.get());
        } finally {
            engine.close();
            StreamPrefetcher.clearPending();
            StreamFlowGrid.clear();
        }
    }

    @Test void requestedFlowGridLoadsMissingPlateWhenSpeculativePrefetchIsDenied() throws Exception {
        var config = StreamsConfig.defaults();
        var engine = new RiverEngine(41, config, (x, z) -> fail("应从磁盘恢复河网"));
        var key = engine.plateAt(200, -900);
        var network = NetworkTracer.assemble(key, List.of(), List.of(), config);
        var entered = new CompletableFuture<Void>();
        var release = new CompletableFuture<Void>();
        var loads = new AtomicInteger();
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey requested) {
                assertEquals(key, requested);
                loads.incrementAndGet();
                entered.complete(null);
                release.join();
                return network;
            }
            @Override public void save(PlateKey requested, RiverNetwork value) {
                fail("磁盘命中不应重新保存");
            }
        });
        engine.setSpeculativePrefetchPermit(() -> false);
        try {
            var keys = new PlateKey[]{key};
            assertFalse(StreamPrefetcher.gridPlatesReady(engine, keys, true));
            entered.get(5, TimeUnit.SECONDS);
            assertFalse(engine.speculativePrefetchAllowed());
            var repeated = StreamPrefetcher.requestPlates(engine, keys, PlateSource.CHUNK_STEP);
            assertFalse(repeated.isDone());
            release.complete(null);
            repeated.get(5, TimeUnit.SECONDS);
            assertTrue(StreamPrefetcher.gridPlatesReady(engine, keys, true));
            assertEquals(1, loads.get(), "重试必须共享同一实际建板任务");
        } finally {
            release.complete(null);
            engine.close();
        }
    }

    @Test void passiveFlowGridScanDoesNotBuildMissingPlate() {
        var engine = new RiverEngine(41, StreamsConfig.defaults(),
                (x, z) -> fail("被动扫描不能采样"));
        engine.setSpeculativePrefetchPermit(() -> false);
        try {
            var keys = new PlateKey[]{engine.plateAt(200, -900)};
            assertFalse(StreamPrefetcher.gridPlatesReady(engine, keys, false));
            assertEquals(0, engine.cachedPlateCount());
            assertTrue(StreamPrefetcher.gridPlatesReady(engine, new PlateKey[0], false));
        } finally {
            engine.close();
        }
    }
}
