package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.Constants;
import dev.streamsreflowing.platform.Services;
import dev.streamsreflowing.worldgen.StreamTerrainCalibration.MutableCtx;
import dev.streamsreflowing.core.river.RiverFlowField;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import dev.streamsreflowing.worldgen.RiverFlowFields;
import dev.streamsreflowing.worldgen.regionprep.FieldForm;
import dev.streamsreflowing.worldgen.regionprep.FieldFormBuilder;
import dev.streamsreflowing.worldgen.regionprep.FormSampler;
import dev.streamsreflowing.worldgen.regionprep.HeightAccuracy;
import java.util.Locale;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;

/** 只有在原精度验证通过后才用密度图采样器；将验证与世界注册分开。 */
final class StreamFormSampling {
    private StreamFormSampling() {}

    static TerrainSampler chooseGradeSampler(TerrainSampler terrainSampler, ChunkGenerator chunkGenerator, RandomState randomState, ServerLevel serverLevel, long l) {
        if (Boolean.getBoolean("streamsreflowing.noformgrades") || !(chunkGenerator instanceof NoiseBasedChunkGenerator)) {
            if (Boolean.getBoolean("streamsreflowing.prepdiag")) {
                Constants.LOG.info("[SR-PREP] grade sampling not attempted: generator is {} (need a noise generator){}", (Object)chunkGenerator.getClass().getName(), (Object)(Boolean.getBoolean("streamsreflowing.noformgrades") ? ", and the kill switch is on" : ""));
            }
            return terrainSampler;
        }
        NoiseBasedChunkGenerator noiseBasedChunkGenerator = (NoiseBasedChunkGenerator)chunkGenerator;
        try {
            NoiseSettings noiseSettings = noiseBasedChunkGenerator.generatorSettings().value().noiseSettings().clampToHeightAccessor(serverLevel);
            var settings = noiseBasedChunkGenerator.generatorSettings();
            var key = new GradeSamplerCache.Key(l, serverLevel.dimension().location().toString(), chunkGenerator.getClass().getName(),
                    settings.unwrapKey().map(k -> k.location().toString()).orElse(""),
                    noiseSettings.minY(), noiseSettings.height(), noiseSettings.getCellWidth(), noiseSettings.getCellHeight(),
                    chunkGenerator.getSeaLevel(), settings.value().useLegacyRandomSource(),
                    Services.PLATFORM.gradeWindowAbove(), Services.PLATFORM.gradeWindowBelow());
            var cache = new GradeSamplerCache(serverLevel.getServer().getWorldPath(LevelResource.ROOT), key);
            if (cache.useReference()) {
                Constants.LOG.info("[SR-GRADE-CALIBRATION] reuse=NO_SPEEDUP sampler=reference");
                return terrainSampler;
            }
            int n = noiseSettings.minY();
            int n2 = noiseSettings.minY() + noiseSettings.height();
            int n3 = Math.max(1, noiseSettings.getCellHeight());
            FieldForm fieldForm = FieldFormBuilder.build(serverLevel.registryAccess(), l, noiseBasedChunkGenerator.generatorSettings().value().useLegacyRandomSource(), randomState.router().finalDensity(), n, n2, n3);
            FormSampler formSampler = new FormSampler(terrainSampler, fieldForm, n, n2, n3, Math.max(1, noiseSettings.getCellWidth()), 0.0, noiseBasedChunkGenerator.getSeaLevel());
            RiverFlowField.BiomeClass biomeClass = RiverFlowFields.classifierFor(serverLevel);
            String inputs = fieldForm.calibrationFingerprint == null ? null : String.join("\n",
                    fieldForm.calibrationFingerprint, Long.toString(ModSetFingerprint.current()),
                    Long.toString(FileNetworkStore.HYDROLOGY_REVISION), Services.networkConfig().toString(),
                    settings.value().defaultBlock().toString(), settings.value().defaultFluid().toString(),
                    Boolean.toString(settings.value().isAquifersEnabled()));
            if (!validate(terrainSampler, formSampler, randomState.router().finalDensity(), biomeClass, cache, inputs)) {
                StreamFormSampling.a(terrainSampler, formSampler, biomeClass);
                return terrainSampler;
            }
            if (Boolean.getBoolean("streamsreflowing.prepdiag")) {
                StreamFormSampling.a(terrainSampler, formSampler);
                Constants.LOG.info("[SR-PREP] grade sampling: accelerated path in use for {}", (Object)serverLevel.dimension().location());
            }
            StreamFormSampling.a((TerrainSampler)formSampler, biomeClass);
            StreamFormSampling.a(terrainSampler, formSampler, biomeClass);
            Constants.LOG.info("Streams Reflowing: stream preparation optimised for {}.", (Object)serverLevel.dimension().location());
            return formSampler;
        }
        catch (RuntimeException runtimeException) {
            if (Boolean.getBoolean("streamsreflowing.prepdiag")) {
                Constants.LOG.info("[SR-PREP] IR grades declined (full stack):", runtimeException);
            }
            return terrainSampler;
        }
    }

    private static void a(TerrainSampler terrainSampler, RiverFlowField.BiomeClass biomeClass) {
        if (!Boolean.getBoolean("streamsreflowing.prepdiag") || biomeClass == null) {
            return;
        }
        try {
            int n = 15;
            int n2 = 211;
            int n3 = 100000;
            long l = System.nanoTime();
            int n4 = 0;
            for (int i = 0; i < 15; ++i) {
                for (int j = 0; j < 15; ++j) {
                    biomeClass.classify(100000 + i * 211, 100000 + j * 211);
                    ++n4;
                }
            }
            l = System.nanoTime() - l;
            long l2 = System.nanoTime();
            for (int i = 0; i < 15; ++i) {
                for (int j = 0; j < 15; ++j) {
                    biomeClass.classify(100000 + i * 211, 100000 + j * 211);
                }
            }
            l2 = System.nanoTime() - l2;
            long l3 = System.nanoTime();
            for (int i = 0; i < 15; ++i) {
                for (int j = 0; j < 15; ++j) {
                    terrainSampler.height(100000 + i * 211, 100000 + j * 211);
                }
            }
            l3 = System.nanoTime() - l3;
            double d = (double)l / (double)n4;
            double d2 = (double)l2 / (double)n4;
            double d3 = (double)l3 / (double)n4;
            Constants.LOG.info("[SR-PREP] cost per column: classify cold {}us, warm {}us; height {}us -> height is {}x a cold classify, {}x a warm one", StreamFormSampling.a(d), StreamFormSampling.a(d2), StreamFormSampling.a(d3), String.format(Locale.ROOT, "%.0f", d > 0.0 ? d3 / d : 0.0), String.format(Locale.ROOT, "%.0f", d2 > 0.0 ? d3 / d2 : 0.0));
        }
        catch (RuntimeException runtimeException) {
            Constants.LOG.info("[SR-PREP] cost probe failed:", runtimeException);
        }
    }

    private static String a(double d) {
        return String.format(Locale.ROOT, "%.2f", d / 1000.0);
    }

    private static void a(TerrainSampler terrainSampler, TerrainSampler terrainSampler2, RiverFlowField.BiomeClass biomeClass) {
        int n = Integer.getInteger("streamsreflowing.iraudit", 0);
        if (n <= 0) {
            return;
        }
        int n2 = 0;
        int n3 = Math.max(3, (int)Math.round(Math.sqrt((double)n / 2.0)));
        int n4 = n3 / 2;
        int[] nArray = new int[4];
        int n5 = 0;
        int n6 = 0;
        double d = 0.0;
        double d2 = 0.0;
        StringBuilder stringBuilder = new StringBuilder();
        long l = System.nanoTime();
        for (int i = 0; i < 2; ++i) {
            int n7 = i == 0 ? 211 : 512;
            for (int j = -n4; j <= n4; ++j) {
                for (int k = -n4; k <= n4; ++k) {
                    double d3;
                    int n8 = j * n7;
                    int n9 = k * n7;
                    if (biomeClass != null && biomeClass.classify(n8, n9) == 2) {
                        ++n2;
                        continue;
                    }
                    try {
                        d3 = terrainSampler2.height(n8, n9) - terrainSampler.height(n8, n9);
                    }
                    catch (RuntimeException runtimeException) {
                        continue;
                    }
                    if (!Double.isFinite(d3)) continue;
                    ++n6;
                    d = Math.max(d, d3);
                    d2 = Math.min(d2, d3);
                    double d4 = Math.abs(d3);
                    int n10 = d4 == 0.0 ? 0 : (d4 <= 3.0 ? 1 : (d4 <= 6.0 ? 2 : 3));
                    nArray[n10] = nArray[n10] + 1;
                    if (HeightAccuracy.inWindow(d3)) continue;
                    ++n5;
                    if (stringBuilder.length() >= 700) continue;
                    stringBuilder.append(String.format(Locale.ROOT, "%n    (%d,%d) d=%.1f", n8, n9, d3));
                }
            }
        }
        Constants.LOG.info("[SR-AUDIT] {} land columns in {}s ({} ocean skipped): {} outside the window (+{}/-{}), highest {}, lowest {} | exact {}, 1-3 {}, 4-6 {}, 7+ {}{}", n6, String.format(Locale.ROOT, "%.1f", (double)(System.nanoTime() - l) / 1.0E9), n2, n5, 3.0, 6.0, d, d2, nArray[0], nArray[1], nArray[2], nArray[3], n5 == 0 ? "" : stringBuilder);
    }

    /** 含水层回退只重测候选，宿主故障和有效陆地不足无法靠候选开关修复。 */
    private static boolean validate(TerrainSampler reference, FormSampler candidate,
            DensityFunction density, RiverFlowField.BiomeClass biomes, GradeSamplerCache cache, String inputs) {
        candidate.setAquiferHandBack(false);
        var calibration = new GradeSamplerCalibration(reference, biomes);
        var verdict = calibration.judgePrimary(candidate, cache, inputs);
        if (verdict.reason() == GradeSamplerCalibration.Reason.REUSED_EXACT) {
            Constants.LOG.info("[SR-GRADE-CALIBRATION] reuse=EXACT sampler=form aquifer=false land={} ocean={} rechecked={}",
                    verdict.land(), verdict.ocean(), GradeSamplerCalibration.RECHECKS);
            return true;
        }
        reportVerdict(verdict, false);
        if (verdict.canRetryAquifer()) {
            var first = verdict.reason();
            candidate.setAquiferHandBack(true);
            verdict = calibration.judgeRetry(candidate, verdict);
            reportVerdict(verdict, true);
            cache.remember(first, verdict.reason());
            if (!verdict.accepted()) candidate.setAquiferHandBack(false);
        }
        if (verdict.reason() == GradeSamplerCalibration.Reason.INACCURATE
                && Boolean.getBoolean("streamsreflowing.prepdiag")) {
            a(candidate, density, verdict.worstX(), verdict.worstZ(),
                    verdict.candidateHeight(), verdict.referenceHeight());
        }
        return verdict.accepted();
    }

    private static void reportVerdict(GradeSamplerCalibration.Verdict verdict, boolean aquifer) {
        Constants.LOG.info("[SR-GRADE-CALIBRATION] 河流坡度采样校准 reason={} aquifer={} land={} ocean={} "
                        + "gridPoints={} "
                        + "outsideWindow={} above={} below={} candidateMs={} referenceMs={} speedup={}",
                verdict.reason(), aquifer, verdict.land(), verdict.ocean(), verdict.land() + verdict.ocean(), verdict.outsideWindow(),
                verdict.above(), verdict.below(), verdict.candidateNanos() / 1_000_000.0,
                verdict.referenceNanos() / 1_000_000.0,
                String.format(Locale.ROOT, "%.2f", verdict.speedup()));
    }

    private static void a(TerrainSampler terrainSampler, DensityFunction densityFunction, int n, int n2, double d, double d2) {
        FormSampler formSampler;
        block8: {
            block7: {
                if (!(terrainSampler instanceof FormSampler)) break block7;
                formSampler = (FormSampler)terrainSampler;
                if (densityFunction != null) break block8;
            }
            return;
        }
        try {
            Constants.LOG.info("[SR-PREP] walkCheck ({},{}) ours={} vanilla={} | both={} pinOnly={} interpOnly={} neither={}", n, n2, d, d2, formSampler.heightWithSemantics(n, n2, true, true), formSampler.heightWithSemantics(n, n2, true, false), formSampler.heightWithSemantics(n, n2, false, true), formSampler.heightWithSemantics(n, n2, false, false));
            int n3 = (int)Math.min(d, d2) - 2;
            int n4 = (int)Math.max(d, d2) + 2;
            double d3 = 0.0;
            int n5 = Integer.MIN_VALUE;
            StringBuilder stringBuilder = new StringBuilder();
            MutableCtx mutableCtx = new MutableCtx(n, 0, n2);
            for (int i = n4; i >= n3; --i) {
                double d4;
                double d5 = formSampler.density(n, i, n2);
                mutableCtx.y = i;
                double d6 = Math.abs(d5 - (d4 = densityFunction.compute(mutableCtx)));
                if (d6 > d3) {
                    d3 = d6;
                    n5 = i;
                }
                stringBuilder.append(String.format(Locale.ROOT, "%n    y=%d ours=%+.6f real=%+.6f d=%.3e%s", i, d5, d4, d6, d4 > formSampler.solidThreshold() ? "  <- real says SOLID" : ""));
            }
            Constants.LOG.info("[SR-PREP] walkCheck density band [{}..{}] worst d={} at y={} -> {}{}", n3, n4, String.format(Locale.ROOT, "%.3e", d3), n5, d3 < 1.0E-9 ? "densities AGREE, so the disagreement is in the column WALK" : "density DIVERGES, so the disagreement is in the TRANSLATION", stringBuilder);
        }
        catch (RuntimeException runtimeException) {
            Constants.LOG.info("[SR-PREP] walkCheck failed:", runtimeException);
        }
    }

    private static void a(TerrainSampler terrainSampler, TerrainSampler terrainSampler2) {
        for (int i = -2; i <= 2; ++i) {
            for (int j = -2; j <= 2; ++j) {
                terrainSampler.height(i * 512, j * 512);
                terrainSampler2.height(i * 512, j * 512);
            }
        }
        long l = 0L;
        long l2 = 0L;
        double d = 0.0;
        int n = 0;
        int n2 = 0;
        double d2 = 0.0;
        double d3 = 0.0;
        int n3 = 0;
        for (int i = -7; i <= 7; ++i) {
            for (int j = -7; j <= 7; ++j) {
                int n4 = i * 211;
                int n5 = j * 211;
                long l3 = System.nanoTime();
                double d4 = terrainSampler.height(n4, n5);
                long l4 = System.nanoTime();
                double d5 = terrainSampler2.height(n4, n5);
                long l5 = System.nanoTime();
                l += l4 - l3;
                l2 += l5 - l4;
                if (Math.abs(d4 - d5) > d) {
                    d = Math.abs(d4 - d5);
                    n = n4;
                    n2 = n5;
                    d2 = d5;
                    d3 = d4;
                }
                ++n3;
            }
        }
        Constants.LOG.info("[SR-PREP] IR-grades benchmark, {} columns: vanilla {} ms, FormEval {} ms ({}x faster), maxDiff={} blocks at ({},{}) ours={} real={}", n3, String.format(Locale.ROOT, "%.1f", (double)l / 1000000.0), String.format(Locale.ROOT, "%.1f", (double)l2 / 1000000.0), String.format(Locale.ROOT, "%.2f", (double)l / (double)Math.max(1L, l2)), d, n, n2, d2, d3);
    }
}
