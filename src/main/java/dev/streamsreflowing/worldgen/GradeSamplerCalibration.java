package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.river.RiverFlowField;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import dev.streamsreflowing.worldgen.regionprep.HeightAccuracy;
import java.util.function.LongSupplier;

/** 在固定双网格上比较精度与成本；含水层回退重测时复用本次校准的宿主证据。 */
final class GradeSamplerCalibration {
    enum Reason {
        ACCEPTED, TOO_FEW_LAND, CLASSIFICATION_FAILURE, REFERENCE_FAILURE,
        NON_FINITE_REFERENCE, CANDIDATE_FAILURE, NON_FINITE_CANDIDATE, INACCURATE, NO_SPEEDUP
    }

    record Verdict(Reason reason, int land, int ocean, int outsideWindow,
                   double above, double below, int worstX, int worstZ,
                   double candidateHeight, double referenceHeight,
                   long candidateNanos, long referenceNanos) {
        boolean accepted() { return reason == Reason.ACCEPTED; }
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
    private final boolean[] classified = new boolean[450];
    private final boolean[] ocean = new boolean[450];
    private final boolean[] sampled = new boolean[450];
    private final double[] heights = new double[450];
    private final long[] nanos = new long[450];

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

    /** 首轮已经取全宿主样本但速度不足时，先计时。只有达到速度要求才补验另一张精度网格。 */
    Verdict judgeRetry(TerrainSampler candidate, Verdict previous) {
        return judge(candidate, previous.reason() == Reason.NO_SPEEDUP);
    }

    private Verdict judge(TerrainSampler candidate, boolean timedFirst) {
        var measured = new Measurement();
        for (int order = 0; order < 450; order++) {
            if (timedFirst && order == 225 && !measured.fastEnough()) {
                return measured.finish(Reason.NO_SPEEDUP);
            }
            int index = timedFirst ? (order + 225) % 450 : order;
            int stride = index < 225 ? 211 : 512;
            int x = (index % 225 / 15 - 7) * stride;
            int z = (index % 15 - 7) * stride;
            try {
                if (!classified[index]) {
                    ocean[index] = biomes != null && biomes.classify(x, z) == TerrainSampler.CLASS_OCEAN;
                    classified[index] = true;
                }
            } catch (RuntimeException failure) {
                return measured.finish(Reason.CLASSIFICATION_FAILURE);
            }
            if (ocean[index]) {
                measured.ocean++;
                continue;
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
            if (!sampled[index]) {
                started = clock.getAsLong();
                try {
                    heights[index] = reference.height(x, z);
                } catch (RuntimeException failure) {
                    return measured.finish(Reason.REFERENCE_FAILURE);
                }
                nanos[index] = clock.getAsLong() - started;
                if (!Double.isFinite(heights[index])) return measured.finish(Reason.NON_FINITE_REFERENCE);
                sampled[index] = true;
            }
            // 第二张网格沿用首次真实调用的参考成本，缓存查表不能参与加速比。
            if (index >= 225) {
                measured.candidateNanos += candidateNanos;
                measured.referenceNanos += nanos[index];
            }
            measured.accept(x, z, actual, heights[index]);
        }
        Reason reason = measured.land < 120 ? Reason.TOO_FEW_LAND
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
