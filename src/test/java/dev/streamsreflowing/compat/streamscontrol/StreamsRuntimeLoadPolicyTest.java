package dev.streamsreflowing.compat.streamscontrol;

import net.shiroha233.roadweaver.api.outgoing.LoadKind;
import net.shiroha233.roadweaver.api.outgoing.RoadLoadSignals;
import net.shiroha233.roadweaver.api.outgoing.RoadLoadSignalsRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 正式运行期预取入口消费同一负载建议，零线程建议必须保持暂停语义。 */
class StreamsRuntimeLoadPolicyTest {
    private static final String OWNER = "streams-load-regression";
    @AfterEach void cleanup() { RoadLoadSignalsRegistry.unregister(OWNER); }

    @Test void zeroRecommendationPausesTheActualPrefetchPermit() {
        RoadLoadSignalsRegistry.register(new Signal() {
            @Override public int recommendedThreadsFor(String consumer, int maximum) {
                assertEquals(CONSUMER_STREAMS, consumer);
                return 0;
            }
        });
        assertEquals(0, StreamsPrewarmService.runtimePrefetchThreads());
    }

    @Test void cruiseAndPregenerationAreConsumedByTheActualPrefetchPermit() {
        RoadLoadSignalsRegistry.register(new Signal() {
            @Override public boolean cpuProtection() { return true; }
        });
        assertEquals(0, StreamsPrewarmService.runtimePrefetchThreads());
        RoadLoadSignalsRegistry.register(new Signal() {
            @Override public LoadKind kind() { return LoadKind.PREGENERATION; }
            @Override public boolean busy() { return true; }
        });
        assertEquals(0, StreamsPrewarmService.runtimePrefetchThreads());
    }

    @Test void foregroundInteractionReducesThreadsWithoutStoppingDemandWork() {
        RoadLoadSignalsRegistry.register(new Signal() {
            @Override public boolean foregroundInteraction() { return true; }
        });
        assertEquals(1, StreamsPrewarmService.runtimePrefetchThreads());
    }

    private static class Signal implements RoadLoadSignals {
        @Override public String ownerId() { return OWNER; }
        @Override public LoadKind kind() { return LoadKind.PREGENERATION; }
        @Override public boolean busy() { return false; }
    }
}
