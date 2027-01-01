package dev.streamsreflowing.compat;

import dev.streamsreflowing.api.RiverPlanApi;
import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.cache.NetworkStore;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.river.Lake;
import dev.streamsreflowing.core.river.NetworkTracer;
import dev.streamsreflowing.core.river.RiverNetwork;
import dev.streamsreflowing.core.river.RiverSegment;
import java.util.AbstractList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StreamsPlanProviderTest {
    @Test void planningReturnsConstructionSectionsAndReusesEmptyValues() {
        var lakes = List.of(new Lake(79, 3, 1, 317, 320, 1, 1, new long[]{1L}));
        var planning = frozen(lakes);
        var construction = frozen(lakes);
        try {
            var session = new StreamsPlanProvider.EngineSession(planning, null);
            for (int x = 300; x < 340; x++) {
                for (int z = 300; z < 340; z++) {
                    var plan = construction.plan(x, z);
                    var expected = new RiverPlanApi.Column(plan.inChannel(), plan.inCorridor(),
                            plan.waterSurfaceY(), plan.bedY(), plan.distance(), plan.width());
                    assertEquals(expected, session.column(x, z));
                }
            }
            assertEquals(79, session.column(320, 320).waterSurfaceY());
            assertTrue(session.lake(317, 320).present());
            assertSame(session.column(320, 380), session.column(320, 381));
            assertSame(session.lake(320, 380), session.lake(320, 381));
        } finally {
            planning.close();
            construction.close();
        }
    }

    @Test void publishedEmptyPlateNeedsOnlyOneLakeCheckPerColumn() {
        var checks = new AtomicInteger();
        var engine = frozen(new AbstractList<>() {
            @Override public Lake get(int index) { throw new IndexOutOfBoundsException(); }
            @Override public int size() { checks.incrementAndGet(); return 0; }
        });
        try {
            var plates = engine.platesNear(320.5, 320.5, 0);
            for (PlateKey plate : plates) engine.networkFor(plate);
            checks.set(0);
            assertEquals(77, engine.planLean(320, 320).waterSurfaceY());
            assertTrue(checks.get() > 0 && checks.get() <= plates.length, "无湖板无需重复七次探查");
        } finally {
            engine.close();
        }
    }

    private static RiverEngine frozen(List<Lake> lakes) {
        var config = StreamsConfig.defaults();
        var engine = new RiverEngine(41, config, (x, z) -> fail("冻结河网不应重采地形"));
        var segments = List.of(new RiverSegment(256, 320, 80, 2, 384, 320, 80, 6));
        engine.setNetworkStore(new NetworkStore() {
            @Override public RiverNetwork load(PlateKey key) {
                return NetworkTracer.assemble(key, segments, lakes, config);
            }
            @Override public void save(PlateKey key, RiverNetwork network) {
                fail("冻结河网不应重新落盘");
            }
        });
        return engine;
    }
}
