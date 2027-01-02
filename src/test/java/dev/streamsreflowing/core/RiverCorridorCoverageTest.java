package dev.streamsreflowing.core;

import dev.streamsreflowing.core.cache.NetworkStore;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.river.NetworkTracer;
import dev.streamsreflowing.core.river.RiverNetwork;
import dev.streamsreflowing.core.river.RiverSegment;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RiverCorridorCoverageTest {
    @Test void missingCoarsePlateRequiresExactStructureCheckWithoutStartingAPlate() {
        var config = StreamsConfig.defaults();
        var engine = new RiverEngine(41, config, (x, z) -> fail("粗筛不能补采地形"));
        try {
            var reads = new java.util.concurrent.atomic.AtomicInteger();
            engine.setNetworkStore(new NetworkStore() {
                public RiverNetwork load(PlateKey key) {
                    reads.incrementAndGet();
                    return NetworkTracer.assemble(key, List.of(), List.of(), config);
                }
                public void save(PlateKey key, RiverNetwork network) { fail("只读河网"); }
            });
            assertTrue(engine.mayTouchStructureCorridor(-3034, -7070, 8));
            assertEquals(0, reads.get());
            assertFalse(engine.corridorNearChunk(-3034, -7070, 8));
            assertTrue(reads.get() > 0);
            assertFalse(engine.mayTouchStructureCorridor(-3034, -7070, 8));
        } finally {
            engine.close();
        }
    }

    @Test void nearbyNarrowStreamCannotHideWiderRiver() {
        // 区块中心是 (8,8)。近溪距中心 34 格，宽河距中心 35 格；只有宽河的岸带能进入原有边距。
        var narrow = new RiverSegment(-40, 42, 80, .5, 64, 42, 80, .5);
        var wide = new RiverSegment(-40, 43, 80, 16, 64, 43, 80, 16);
        assertFalse(nearChunk(List.of(narrow)));
        assertTrue(nearChunk(List.of(wide)));
        assertTrue(nearChunk(List.of(narrow, wide)));
        assertFalse(nearChunk(List.of()));
    }

    private static boolean nearChunk(List<RiverSegment> segments) {
        var config = StreamsConfig.defaults();
        var engine = new RiverEngine(41, config, (x, z) -> fail("夹具不应重采地形"));
        try {
            engine.setNetworkStore(new NetworkStore() {
                public RiverNetwork load(PlateKey key) { return NetworkTracer.assemble(key, segments, List.of(), config); }
                public void save(PlateKey key, RiverNetwork network) { fail("夹具不应写河网"); }
            });
            return engine.corridorNearChunk(0, 0, 16);
        } finally {
            engine.close();
        }
    }
}
