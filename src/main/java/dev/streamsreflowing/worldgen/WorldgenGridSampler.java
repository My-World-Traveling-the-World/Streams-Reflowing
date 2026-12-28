package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.compat.streamscontrol.StreamsGpuTerrainSampler;
import dev.streamsreflowing.core.river.RiverFlowField;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import dev.streamsreflowing.worldgen.compat.RTFBridge;
import net.minecraft.server.level.ServerLevel;

/** 让逐列取高与 GPU 批采样共用同一份地形来源和海洋分类。 */
class WorldgenGridSampler implements StreamsGpuTerrainSampler.ContextSource {
    private final ServerLevel level;
    private final TerrainSampler landHeight;
    private final TerrainSampler nativeHeight;
    private final boolean fastOceanSkip;
    private final RTFBridge.Handle rtf;
    private final RiverFlowField.BiomeClass biomeClass;

    WorldgenGridSampler(ServerLevel level, TerrainSampler landHeight, TerrainSampler nativeHeight,
                        boolean fastOceanSkip, RTFBridge.Handle rtf, RiverFlowField.BiomeClass biomeClass) {
        this.level = level;
        this.landHeight = landHeight;
        this.nativeHeight = nativeHeight;
        this.fastOceanSkip = fastOceanSkip;
        this.rtf = rtf;
        this.biomeClass = biomeClass;
    }

    @Override
    public double height(int x, int z) {
        double known = knownGridHeight(x, z);
        return Double.isNaN(known) ? sampleGridHeight(x, z) : known;
    }

    @Override
    public double knownGridHeight(int x, int z) {
        // RTF 的河道标记不能代替海洋判定。
        return fastOceanSkip && biomeClass.classify(x, z) == CLASS_OCEAN ? OCEAN_SKIP_HEIGHT : Double.NaN;
    }

    @Override
    public double sampleGridHeight(int x, int z) {
        return rtf != null ? rtf.height(x, z) : landHeight.height(x, z);
    }

    @Override
    public void heightsBatch(int[] xs, int[] zs, double[] heights, int count) {
        // 批量接口沿用陆地采样器，海洋列在原位置直接写哨兵。
        for (int i = 0; i < count; i++) {
            double known = knownGridHeight(xs[i], zs[i]);
            heights[i] = Double.isNaN(known) ? landHeight.height(xs[i], zs[i]) : known;
        }
    }

    @Override
    public double groundHeightExact(int x, int z) {
        return Double.isNaN(knownGridHeight(x, z)) ? nativeHeight.height(x, z) : OCEAN_SKIP_HEIGHT;
    }

    @Override
    public StreamsGpuTerrainSampler.SamplerContext gpuContext() {
        // 分段修正和 RTF 高度不能由原版海床计算代替。
        if (rtf != null || landHeight != nativeHeight) return null;
        return new StreamsGpuTerrainSampler.SamplerContext(level, landHeight, fastOceanSkip, biomeClass);
    }
}
