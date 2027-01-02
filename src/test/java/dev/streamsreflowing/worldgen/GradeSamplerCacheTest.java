package dev.streamsreflowing.worldgen;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static dev.streamsreflowing.worldgen.GradeSamplerCalibration.Reason.*;
import static org.junit.jupiter.api.Assertions.*;

class GradeSamplerCacheTest {
    private static GradeSamplerCache.Key key(long seed, int height) {
        return new GradeSamplerCache.Key(seed, "minecraft:overworld", "noise", "minecraft:overworld",
                -64, height, 4, 8, 63, false, 3, 6);
    }

    @Test void reopeningRequiresTwoSlowCandidatesAndTheSameInputs(@TempDir Path save) throws Exception {
        var cache = new GradeSamplerCache(save, key(21, 384));
        cache.remember(NO_SPEEDUP, ACCEPTED);
        assertFalse(cache.useReference());
        cache.remember(INACCURATE, NO_SPEEDUP);
        assertFalse(cache.useReference());
        cache.remember(NO_SPEEDUP, NO_SPEEDUP);
        assertTrue(new GradeSamplerCache(save, key(21, 384)).useReference());
        assertFalse(new GradeSamplerCache(save.resolve("other"), key(21, 384)).useReference());
        assertFalse(new GradeSamplerCache(save, key(24, 384)).useReference());
        assertFalse(new GradeSamplerCache(save, key(21, 512)).useReference());
        Files.writeString(save.resolve("streamsreflowing/minecraft_overworld/grade-reference-v1.txt"), "broken");
        assertFalse(cache.useReference());
    }

    @Test void exactPrimaryRechecksBothGridsAndInvalidatesChangedInputs(@TempDir Path save) throws Exception {
        var calls = new AtomicInteger();
        var cache = new GradeSamplerCache(save, key(21, 384));
        assertEquals(ACCEPTED, judge(cache, "tree-a", 0, false, calls));
        assertEquals(450, calls.getAndSet(0));
        assertEquals(REUSED_EXACT, judge(new GradeSamplerCache(save, key(21, 384)), "tree-a", 0, false, calls));
        assertEquals(GradeSamplerCalibration.RECHECKS, calls.getAndSet(0));
        assertEquals(ACCEPTED, judge(cache, null, 0, false, calls));
        assertEquals(450, calls.getAndSet(0));
        assertEquals(ACCEPTED, judge(cache, "tree-b", 0, false, calls));
        assertEquals(450, calls.getAndSet(0));
        assertEquals(ACCEPTED, judge(cache, "tree-b", 0, true, calls));
        assertEquals(420, calls.getAndSet(0));
        assertEquals(ACCEPTED, judge(new GradeSamplerCache(save, key(22, 384)), "tree-b", 0, true, calls));
        assertEquals(420, calls.getAndSet(0));
        assertEquals(ACCEPTED, judge(new GradeSamplerCache(save, key(22, 512)), "tree-b", 0, true, calls));
        assertEquals(420, calls.getAndSet(0));
        Files.writeString(save.resolve("streamsreflowing/minecraft_overworld/grade-form-exact-v1.txt"), "bad");
        assertEquals(ACCEPTED, judge(new GradeSamplerCache(save, key(22, 512)), "tree-b", 0, true, calls));
        assertEquals(420, calls.get());
    }

    @Test void toleratedDifferencesNeverSeedReuseAndWitnessDriftTriggersFullCalibration(@TempDir Path save) {
        var calls = new AtomicInteger();
        var cache = new GradeSamplerCache(save, key(1, 384));
        assertEquals(ACCEPTED, judge(cache, "density", 1, false, calls));
        assertFalse(cache.hasExactEvidence());
        assertEquals(ACCEPTED, judge(cache, "density", 0, false, calls));
        calls.set(0);
        assertEquals(INACCURATE, judge(cache, "density", 10, false, calls));
        assertEquals(450, calls.get(), "复核失败时原始宿主列可供本轮完整校准使用");
        assertFalse(cache.hasExactEvidence());
    }

    private static GradeSamplerCalibration.Reason judge(GradeSamplerCache cache, String inputs, int delta,
                                                          boolean oceanAtZero, AtomicInteger calls) {
        var clock = new AtomicLong();
        var calibration = new GradeSamplerCalibration((x, z) -> {
            clock.addAndGet(100);
            calls.incrementAndGet();
            return x - z;
        }, (x, z) -> oceanAtZero && x == 0 ? 2 : 0, clock::get);
        return calibration.judgePrimary((x, z) -> {
            clock.addAndGet(10);
            return x - z + delta;
        }, cache, inputs).reason();
    }
}
