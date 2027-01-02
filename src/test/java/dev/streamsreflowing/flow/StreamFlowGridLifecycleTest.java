package dev.streamsreflowing.flow;

import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.cache.NetworkStore;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.river.NetworkTracer;
import dev.streamsreflowing.core.river.RiverNetwork;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 在正式网格计算中切换缓存代际，旧结果和未完成标记均不得进入下个世界。 */
class StreamFlowGridLifecycleTest {
    @Test void invalidatedGridDoesNotLeaveAnOldEvictionTicket() {
        var config = StreamsConfig.defaults();
        var engine = new RiverEngine(41, config, (x, z) -> fail("应读取空河网"));
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey key) {
                return NetworkTracer.assemble(key, List.of(), List.of(), config);
            }
            @Override public void save(PlateKey key, RiverNetwork network) { fail("无需重存"); }
        });
        try {
            StreamFlowGrid.getOrBuild(null, engine, null, null, false, 0, 0);
            StreamFlowGrid.invalidateArea(0, 0, 16);
            for (int i = 1; i < 4096; i++) {
                StreamFlowGrid.getOrBuild(null, engine, null, null, false, i, 0);
            }
            StreamFlowGrid.getOrBuild(null, engine, null, null, false, 0, 0);
            StreamFlowGrid.getOrBuild(null, engine, null, null, false, 4096, 0);
            assertNotNull(StreamFlowGrid.peek(0, 0));
            assertNull(StreamFlowGrid.peek(1, 0));
        } finally {
            engine.close();
            StreamFlowGrid.clear();
        }
    }

    @Test void clearingWhileAFormalGridBuildIsRunningForbidsLatePublication() throws Exception {
        var config = StreamsConfig.defaults();
        var engine = new RiverEngine(41, config, (x, z) -> fail("应从磁盘读空河网"));
        var entered = new CompletableFuture<Void>();
        var release = new CompletableFuture<Void>();
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey key) {
                entered.complete(null);
                release.join();
                return NetworkTracer.assemble(key, List.of(), List.of(), config);
            }
            @Override public void save(PlateKey key, RiverNetwork network) { fail("无需重存"); }
        });
        var worker = Executors.newSingleThreadExecutor();
        try {
            var build = worker.submit(() -> StreamFlowGrid.getOrBuild(null, engine,
                    null, null, false, 31, 34));
            entered.get(5, TimeUnit.SECONDS);
            StreamFlowGrid.clear();
            release.complete(null);
            build.get(5, TimeUnit.SECONDS);
            assertNull(StreamFlowGrid.peek(31, 34), "清理前启动的正式构建不得重新发布");
            StreamFlowGrid.getOrBuild(null, engine, null, null, false, 31, 34);
            assertNotNull(StreamFlowGrid.peek(31, 34), "新代际允许正常构建");
        } finally {
            release.complete(null);
            engine.close();
            worker.shutdownNow();
            StreamFlowGrid.clear();
        }
    }

    @Test void clearAlsoRemovesTheIncompleteMarker() {
        var engine = new RiverEngine(41, StreamsConfig.defaults(), (x, z) -> fail("临时网格不建缺板"));
        try {
            StreamFlowGrid.buildProvisional(null, engine, null, null, false, 31, 34);
            assertTrue(StreamFlowGrid.isIncomplete(31, 34));
            StreamFlowGrid.clear();
            assertFalse(StreamFlowGrid.isIncomplete(31, 34));
            assertNull(StreamFlowGrid.peek(31, 34));
        } finally { engine.close(); StreamFlowGrid.clear(); }
    }
}
