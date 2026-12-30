package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.terrain.CachingTerrainSampler;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorldgenGridSamplerTest {
    private static WorldgenGridSampler sampler(TerrainSampler land, TerrainSampler nativeHeight) {
        return new WorldgenGridSampler(land, nativeHeight, true, null,
                (x, z) -> x < 0 ? TerrainSampler.CLASS_OCEAN : TerrainSampler.CLASS_LAND);
    }

    @Test void correctedLandAndNativeGroundRemainSeparateThroughCaching() {
        var source = sampler((x, z) -> x - z + 70, (x, z) -> 75);
        var wrapped = new CachingTerrainSampler(new CachingTerrainSampler(source, 32), 32);
        assertEquals(TerrainSampler.OCEAN_SKIP_HEIGHT, wrapped.knownGridHeight(-1, 7));
        assertTrue(Double.isNaN(wrapped.knownGridHeight(1, 7)));
        assertEquals(64, wrapped.sampleGridHeight(1, 7));
        assertEquals(64, wrapped.knownGridHeight(1, 7));
        assertEquals(1, wrapped.stats().computations());
        assertEquals(75, wrapped.groundHeightExact(1, 7));
        assertEquals(TerrainSampler.OCEAN_SKIP_HEIGHT, wrapped.groundHeightExact(-1, 7));
    }

    @Test void batchSkipsOceanAndPreservesOrderAndUnusedTail() {
        TerrainSampler land = (x, z) -> {
            if (x < 0) fail("海洋列不应送入陆地采样器");
            return x - z;
        };
        var source = sampler(land, land);
        var heights = new double[]{0, 0, 0, 99};
        source.heightsBatch(new int[]{3, -1, 2}, new int[]{3, 0, 7}, heights, 3);
        assertArrayEquals(new double[]{0, TerrainSampler.OCEAN_SKIP_HEIGHT, -5, 99}, heights);
    }
}
