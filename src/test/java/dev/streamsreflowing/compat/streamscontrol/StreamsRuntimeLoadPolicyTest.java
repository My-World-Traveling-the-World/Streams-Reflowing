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

    @Test void requiredGenerationSamplingScalesWhileExclusivePrefetchRemainsPaused() {
        String heap = "plaincraft.autotune.heapPressure";
        String previous = System.getProperty(heap);
        RoadLoadSignalsRegistry.register(new Signal() {
            @Override public String ownerId() { return "chunky-autogen"; }
            @Override public int recommendedThreadsFor(String consumer, int maximum) {
                return consumer.equals("streams-generation") ? maximum : -1;
            }
        });
        try {
            StreamsSamplerModeController.setChunkyExclusive(true);
            int[] expected = {14, 10, 7, 1};
            for (int pressure = 0; pressure < expected.length; pressure++) {
                System.setProperty(heap, Integer.toString(pressure));
                StreamsSamplerModeController.setGenerationThreads(StreamsRuntimeLoadPolicy.generationThreads(14));
                assertEquals(expected[pressure], StreamsSamplerModeController.threadPoolThreadLimit());
                assertEquals(0, StreamsPrewarmService.runtimePrefetchThreads());
            }
            RoadLoadSignalsRegistry.unregister("chunky-autogen");
            assertEquals(0, StreamsRuntimeLoadPolicy.generationThreads(14));
        } finally {
            if (previous == null) System.clearProperty(heap); else System.setProperty(heap, previous);
            StreamsSamplerModeController.setChunkyExclusive(false);
            RoadLoadSignalsRegistry.unregister("chunky-autogen");
        }
        assertEquals(StreamsRuntimeLoadPolicy.samplerLimit(), StreamsSamplerModeController.threadPoolThreadLimit());
    }

    @Test void preflightUsesDedicatedSamplerBudgetAndReleasesItAfterCancellation() {
        RoadLoadSignalsRegistry.register(new Signal() {
            @Override public String ownerId() { return "chunky-autogen"; }
            @Override public int recommendedThreadsFor(String consumer, int maximum) {
                return consumer.equals("streams-preflight") ? maximum : 1;
            }
        });
        try {
            int target = StreamsRuntimeLoadPolicy.preflightThreads(14);
            assertEquals(14, target);
            StreamsSamplerModeController.setPreflightThreads(target);
            assertEquals(14, StreamsSamplerModeController.threadPoolThreadLimit());
            StreamsSamplerModeController.setPreflightThreads(1);
            assertEquals(1, StreamsSamplerModeController.threadPoolThreadLimit());
        } finally {
            RoadLoadSignalsRegistry.unregister("chunky-autogen");
            StreamsSamplerModeController.setPreflightThreads(0);
        }
        assertEquals(0, StreamsRuntimeLoadPolicy.preflightThreads(14));
        assertEquals(StreamsRuntimeLoadPolicy.samplerLimit(), StreamsSamplerModeController.threadPoolThreadLimit());
    }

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

    @Test void pressureCapsBothOwnersAndSamplingAndRetainsProgress() {
        String heap = "plaincraft.autotune.heapPressure";
        String frame = "plaincraft.autotune.framePressure";
        String oldHeap = System.getProperty(heap);
        String oldFrame = System.getProperty(frame);
        RoadLoadSignalsRegistry.register(new Signal() {
            @Override public int recommendedThreadsFor(String consumer, int maximum) { return 5; }
        });
        try {
            System.clearProperty(heap);
            System.setProperty(frame, "1");
            assertTrue(StreamsPrewarmService.runtimePrefetchThreads() <= 2);
            assertEquals(2, StreamsSamplerModeController.threadPoolThreadLimit());
            assertEquals(16, StreamsRuntimeLoadPolicy.queueLimit(16));
            System.setProperty(frame, "2");
            assertEquals(1, StreamsPrewarmService.runtimePrefetchThreads());
            assertEquals(1, StreamsSamplerModeController.threadPoolThreadLimit());
            System.setProperty(frame, "3");
            assertEquals(1, StreamsRuntimeLoadPolicy.queueLimit(16));
            System.setProperty(frame, "1");
            for (int pressure = 1; pressure <= 3; pressure++) {
                System.setProperty(heap, Integer.toString(pressure));
                assertEquals(1, StreamsPrewarmService.runtimePrefetchThreads());
                assertEquals(1, StreamsSamplerModeController.threadPoolThreadLimit());
                assertEquals(pressure == 1 ? 16 : 1, StreamsRuntimeLoadPolicy.queueLimit(16));
            }
            System.setProperty(heap, "0");
            assertEquals(2, StreamsSamplerModeController.threadPoolThreadLimit());
        } finally {
            if (oldHeap == null) System.clearProperty(heap); else System.setProperty(heap, oldHeap);
            if (oldFrame == null) System.clearProperty(frame); else System.setProperty(frame, oldFrame);
        }
    }

    private static class Signal implements RoadLoadSignals {
        @Override public String ownerId() { return OWNER; }
        @Override public LoadKind kind() { return LoadKind.PREGENERATION; }
        @Override public boolean busy() { return false; }
    }
}
