package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.river.RiverFlowField;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import dev.streamsreflowing.worldgen.regionprep.HeightAccuracy;
import java.util.function.LongSupplier;

/** 在固定双网格上比较精度与成本；含水层回退重测时复用本次校准的宿主证据。 */
final class GradeSamplerCalibration {
    private static final int GRID_SIZE = 15 * 15;
    private static final int POINTS = 2 * GRID_SIZE;
    private static final int MIN_LAND = 120;
    static final int RECHECKS = 16;

    enum Reason {
        ACCEPTED, REUSED_EXACT, TOO_FEW_LAND, CLASSIFICATION_FAILURE, REFERENCE_FAILURE,
        NON_FINITE_REFERENCE, CANDIDATE_FAILURE, NON_FINITE_CANDIDATE, INACCURATE, NO_SPEEDUP
    }

    record Verdict(Reason reason, int land, int ocean, int outsideWindow,
                   double above, double below, int worstX, int worstZ,
                   double candidateHeight, double referenceHeight,
                   long candidateNanos, long referenceNanos) {
        boolean accepted() { return reason == Reason.ACCEPTED || reason == Reason.REUSED_EXACT; }
        boolean canRetryAquifer() {
            return reason == Reason.CANDIDATE_FAILURE || reason == Reason.NON_FINITE_CANDIDATE
                    || reason == Reason.INACCURATE || reason == Reason.NO_SPEEDUP;
        }
        double speedup() {
            return candidateNanos > 0 ? (double) referenceNanos / candidateNanos : 0;
        }
    }

    private final TerrainSampler reference;
    private final RiverFlowField.BiomeClass biomes;
    private final LongSupplier clock;
    private final boolean[] classified = new boolean[POINTS];
    private final boolean[] ocean = new boolean[POINTS];
    private final boolean[] sampled = new boolean[POINTS];
    private final double[] heights = new double[POINTS];
    private final long[] nanos = new long[POINTS];

    GradeSamplerCalibration(TerrainSampler reference, RiverFlowField.BiomeClass biomes) {
        this(reference, biomes, System::nanoTime);
    }

    GradeSamplerCalibration(TerrainSampler reference, RiverFlowField.BiomeClass biomes, LongSupplier clock) {
        this.reference = reference;
        this.biomes = biomes;
        this.clock = clock;
    }

    Verdict judge(TerrainSampler candidate) {
        return judge(candidate, false);
    }

    Verdict judgePrimary(TerrainSampler candidate, GradeSamplerCache cache, String inputs) {
        if (inputs != null && cache.hasExactEvidence()) {
            int[] land = new int[POINTS];
            int count = 0;
            try {
                for (int index = 0; index < POINTS; index++) {
                    if (!isOcean(index)) land[count++] = index;
                }
                if (count >= MIN_LAND && cache.canReuseExact(inputs, ocean)) {
                    if (recheck(candidate, land, count)) {
                        return new Verdict(Reason.REUSED_EXACT, count, POINTS - count, 0, 0, 0, 0, 0, 0, 0, 0, 0);
                    }
                    cache.invalidateExact();
                }
            } catch (RuntimeException ignored) {
                // 复核失败交回完整校准，沿用其明确拒因与含水层重试。
            }
        }
        var verdict = judge(candidate);
        cache.rememberExact(inputs, ocean, verdict);
        return verdict;
    }

    /** 对两张网格按有效陆地的分位取点，任何差异均重新执行完整校准。 */
    private boolean recheck(TerrainSampler candidate, int[] land, int count) {
        for (int probe = 0; probe < RECHECKS; probe++) {
            int index = land[(2 * probe + 1) * count / (2 * RECHECKS)];
            int x = x(index), z = z(index);
            double value = candidate.height(x, z);
            if (!Double.isFinite(value) || value != referenceHeight(index, x, z)) return false;
        }
        return true;
    }

    private static int x(int index) {
        return (index % GRID_SIZE / 15 - 7) * (index < GRID_SIZE ? 211 : 512);
    }

    private static int z(int index) {
        return (index % 15 - 7) * (index < GRID_SIZE ? 211 : 512);
    }

    private boolean isOcean(int index) {
        if (!classified[index]) {
            ocean[index] = biomes != null && biomes.classify(x(index), z(index)) == TerrainSampler.CLASS_OCEAN;
            classified[index] = true;
        }
        return ocean[index];
    }

    private double referenceHeight(int index, int x, int z) {
        if (!sampled[index]) {
            long started = clock.getAsLong();
            heights[index] = reference.height(x, z);
            nanos[index] = clock.getAsLong() - started;
            sampled[index] = Double.isFinite(heights[index]);
        }
        return heights[index];
    }

    /** 首轮已经取全宿主样本但速度不足时，先计时。只有达到速度要求才补验另一张精度网格。 */
    Verdict judgeRetry(TerrainSampler candidate, Verdict previous) {
        return judge(candidate, previous.reason() == Reason.NO_SPEEDUP);
    }

    private Verdict judge(TerrainSampler candidate, boolean timedFirst) {
        var measured = new Measurement();
        for (int order = 0; order < POINTS; order++) {
            if (timedFirst && order == GRID_SIZE && !measured.fastEnough()) {
                return measured.finish(Reason.NO_SPEEDUP);
            }
            int index = timedFirst ? (order + GRID_SIZE) % POINTS : order;
            int x = x(index), z = z(index);
            try {
                if (isOcean(index)) {
                    measured.ocean++;
                    continue;
                }
            } catch (RuntimeException failure) {
                return measured.finish(Reason.CLASSIFICATION_FAILURE);
            }
            long started = clock.getAsLong();
            double actual;
            try {
                actual = candidate.height(x, z);
            } catch (RuntimeException failure) {
                return measured.finish(Reason.CANDIDATE_FAILURE);
            }
            long candidateNanos = clock.getAsLong() - started;
            if (!Double.isFinite(actual)) return measured.finish(Reason.NON_FINITE_CANDIDATE);
            try {
                if (!Double.isFinite(referenceHeight(index, x, z))) return measured.finish(Reason.NON_FINITE_REFERENCE);
            } catch (RuntimeException failure) {
                return measured.finish(Reason.REFERENCE_FAILURE);
            }
            // 第二张网格沿用首次真实调用的参考成本，缓存查表不能参与加速比。
            if (index >= GRID_SIZE) {
                measured.candidateNanos += candidateNanos;
                measured.referenceNanos += nanos[index];
            }
            measured.accept(x, z, actual, heights[index]);
        }
        Reason reason = measured.land < MIN_LAND ? Reason.TOO_FEW_LAND
                : measured.outside > 0 ? Reason.INACCURATE
                : measured.fastEnough() ? Reason.ACCEPTED : Reason.NO_SPEEDUP;
        return measured.finish(reason);
    }

    /** 一轮比较的汇总独立于参考缓存，回退前后的候选统计互不混入。 */
    private static final class Measurement {
        int land, ocean, outside, worstX, worstZ;
        double above, below, worstDifference, candidateHeight, referenceHeight;
        long candidateNanos, referenceNanos;

        boolean fastEnough() {
            return candidateNanos > 0 && (double) referenceNanos / candidateNanos >= 1.1;
        }

        void accept(int x, int z, double actual, double expected) {
            double difference = actual - expected;
            land++;
            above = Math.max(above, difference);
            below = Math.min(below, difference);
            if (!HeightAccuracy.inWindow(difference)) outside++;
            if (Math.abs(difference) > worstDifference) {
                worstDifference = Math.abs(difference);
                worstX = x;
                worstZ = z;
                candidateHeight = actual;
                referenceHeight = expected;
            }
        }

        Verdict finish(Reason reason) {
            return new Verdict(reason, land, ocean, outside, above, below, worstX, worstZ,
                    candidateHeight, referenceHeight, candidateNanos, referenceNanos);
        }
    }
}
