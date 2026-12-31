package dev.streamsreflowing.worldgen;

import java.nio.file.Files;
import java.nio.file.Path;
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
}
