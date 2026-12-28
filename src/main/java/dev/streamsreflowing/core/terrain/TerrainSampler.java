/*
 * Decompiled with CFR 0.152.
 */
package dev.streamsreflowing.core.terrain;

@FunctionalInterface
public interface TerrainSampler {
    public static final int CLASS_LAND = 0;
    public static final int CLASS_RIVER = 1;
    public static final int CLASS_OCEAN = 2;
    // 批采样和逐列采样都用同一哨兵，Y=0 是合法地形高度。
    double OCEAN_SKIP_HEIGHT = -1000.0;

    default public int waterBiomeClass(int n, int n2) {
        return 0;
    }

    default public int waterBiomeClassAt(int n, int n2, int n3) {
        return this.waterBiomeClass(n, n3);
    }

    default public boolean outletBiomeOk(int n, int n2, int n3) {
        return true;
    }

    default public double riverSurface(int n, int n2) {
        return Double.NaN;
    }

    public double height(int var1, int var2);

    /** 只有不改变网格高度的包装器才向下转交批采样。带校准值的包装器保留自己的取高逻辑。 */
    default TerrainSampler gridHeightSource() {
        return this;
    }

    /** 粗网格先查已完成列及确定的海洋哨兵。NaN 表示该角点仍需送采样池。 */
    default double knownGridHeight(int x, int z) {
        return Double.NaN;
    }

    /** 只接收同一采样器在 knownGridHeight 中返回 NaN 的角点，沿用普通高度语义。 */
    default double sampleGridHeight(int x, int z) {
        return height(x, z);
    }

    /** 由实现显式声明等价查询；默认分表，地表水面查询始终独立。 */
    default HeightQuerySharing heightQuerySharing() {
        return HeightQuerySharing.SEPARATE;
    }

    enum HeightQuerySharing {
        SEPARATE, GROUND_EXACT, HEIGHT_GROUND, HEIGHT_EXACT, ALL_GROUND;

        /** 只有普通高度与精确地面实际使用同一采样对象时，调用方才能传入 true。 */
        public static HeightQuerySharing forGradePolicy(int policy, boolean sameHeightAndExact) {
            if (sameHeightAndExact) return policy == 1 ? HEIGHT_EXACT : ALL_GROUND;
            return policy == 0 ? GROUND_EXACT : policy == 2 ? HEIGHT_GROUND : SEPARATE;
        }
    }

    default public double surfaceHeight(int n, int n2) {
        return this.height(n, n2);
    }

    default public double groundHeight(int n, int n2) {
        return this.height(n, n2);
    }

    default public boolean hasEstimate() {
        return false;
    }

    default public boolean useHybridGridFill() {
        return false;
    }

    default public double estimate(int n, int n2) {
        return this.height(n, n2);
    }

    default public double groundHeightExact(int n, int n2) {
        return this.groundHeight(n, n2);
    }

    default public boolean bakedCalibration() {
        return false;
    }

    default public boolean batchCapable() {
        return false;
    }

    default public void heightsBatch(int[] nArray, int[] nArray2, double[] dArray, int n) {
        for (int i = 0; i < n; ++i) {
            dArray[i] = this.height(nArray[i], nArray2[i]);
        }
    }

    default public boolean openAt(int n, int n2, int n3) {
        return (double)n2 > this.height(n, n3);
    }
}

