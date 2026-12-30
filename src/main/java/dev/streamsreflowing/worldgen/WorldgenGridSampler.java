package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.river.RiverFlowField;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import dev.streamsreflowing.worldgen.compat.RTFBridge;

/** 让逐列取高与 批采样共用同一份地形来源和海洋分类。 */
class WorldgenGridSampler implements TerrainSampler {
    private final TerrainSampler landHeight;
    private final TerrainSampler nativeHeight;
    private final boolean fastOceanSkip;
    private final RTFBridge.Handle rtf;
    private final RiverFlowField.BiomeClass biomeClass;

    WorldgenGridSampler(TerrainSampler landHeight, TerrainSampler nativeHeight,
                        boolean fastOceanSkip, RTFBridge.Handle rtf, RiverFlowField.BiomeClass biomeClass) {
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
}
