package dev.streamsreflowing.worldgen;

import static org.junit.jupiter.api.Assertions.*;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** 用可控计算成本验证回退判定、参考复用和有效输入不足的终态。 */
class GradeSamplerCalibrationTest {
    @Test void aquiferCanTurnASlowCandidateIntoAFasterOneWithoutRepeatingReferenceOrBiomes() {
        var clock = new AtomicLong();
        var referenceCalls = new AtomicInteger();
        var classifications = new AtomicInteger();
        TerrainSampler reference = (x, z) -> {
            referenceCalls.incrementAndGet();
            clock.addAndGet(100);
            return 70;
        };
        var calibration = new GradeSamplerCalibration(reference, (x, z) -> {
            classifications.incrementAndGet();
            return 0;
        }, clock::get);
        var first = calibration.judge((x, z) -> {
            clock.addAndGet(120);
            return 70;
        });
        assertEquals(GradeSamplerCalibration.Reason.NO_SPEEDUP, first.reason());
        assertTrue(first.canRetryAquifer());
        var second = calibration.judgeRetry((x, z) -> {
            clock.addAndGet(20);
            return 70;
        }, first);
        assertTrue(second.accepted());
        assertEquals(450, second.land());
        assertEquals(5.0, second.speedup());
        assertEquals(450, referenceCalls.get());
        assertEquals(450, classifications.get());
        assertEquals(first.referenceNanos(), second.referenceNanos());
    }

    @Test void slowRetryStopsAfterTimingButFastRetryMustValidateBothGrids() {
        var clock = new AtomicLong();
        var calibration = new GradeSamplerCalibration((x, z) -> {
            clock.addAndGet(100);
            return 70;
        }, null, clock::get);
        TerrainSampler slow = (x, z) -> {
            clock.addAndGet(105);
            return 70;
        };
        var first = calibration.judge(slow);
        var retry = calibration.judgeRetry(slow, first);
        assertEquals(GradeSamplerCalibration.Reason.NO_SPEEDUP, retry.reason());
        assertEquals(225, retry.land());
        assertEquals(first.referenceNanos(), retry.referenceNanos());
        var inaccurate = calibration.judgeRetry((x, z) -> {
            clock.addAndGet(20);
            return x == 211 ? 120 : 70;
        }, first);
        assertEquals(GradeSamplerCalibration.Reason.INACCURATE, inaccurate.reason());
        assertEquals(450, inaccurate.land());
    }

    @Test void tooFewLandColumnsCannotBeFixedByAquiferMode() {
        var calls = new AtomicInteger();
        var calibration = new GradeSamplerCalibration((x, z) -> {
            calls.incrementAndGet();
            return 70;
        }, (x, z) -> 2);
        var verdict = calibration.judge((x, z) -> { fail("海洋快路不应触发候选"); return 0; });
        assertEquals(GradeSamplerCalibration.Reason.TOO_FEW_LAND, verdict.reason());
        assertFalse(verdict.canRetryAquifer());
        assertEquals(0, calls.get());
    }

    @Test void referenceFailureAndNonFiniteReferenceAreIndependentOfTheCandidateSwitch() {
        TerrainSampler[] references = {
            (x, z) -> { throw new IllegalStateException("宿主失败"); },
            (x, z) -> Double.NaN
        };
        for (var reference : references) {
            var verdict = new GradeSamplerCalibration(reference, null).judge((x, z) -> 70);
            assertFalse(verdict.accepted());
            assertFalse(verdict.canRetryAquifer());
        }
    }

    @Test void partialCandidateFailureReusesCompletedEvidenceAndStillChecksEveryColumn() {
        var clock = new AtomicLong();
        var references = new AtomicInteger();
        var candidates = new AtomicInteger();
        var calibration = new GradeSamplerCalibration((x, z) -> {
            references.incrementAndGet();
            clock.addAndGet(100);
            return x - z;
        }, null, clock::get);
        var failed = calibration.judge((x, z) -> {
            if (candidates.incrementAndGet() == 40) throw new IllegalStateException("候选暂不可用");
            clock.addAndGet(10);
            return x - z;
        });
        assertEquals(GradeSamplerCalibration.Reason.CANDIDATE_FAILURE, failed.reason());
        assertTrue(failed.canRetryAquifer());
        var recovered = calibration.judge((x, z) -> {
            clock.addAndGet(10);
            return x - z;
        });
        assertTrue(recovered.accepted());
        assertEquals(450, recovered.land());
        assertEquals(450, references.get());
    }

    @Test void inaccurateAndNonFiniteCandidatesRemainEligibleForAquiferRecovery() {
        for (double height : new double[]{Double.NaN, 500}) {
            var verdict = new GradeSamplerCalibration((x, z) -> 70, null).judge((x, z) -> height);
            assertFalse(verdict.accepted());
            assertTrue(verdict.canRetryAquifer());
        }
    }
}
