package dev.streamsreflowing.worldgen;

import com.google.common.hash.Hashing;
import dev.streamsreflowing.Constants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

/** 存档内的采样选择。加速器只记首选模式全量校准逐点相等的证据。 */
final class GradeSamplerCache {
    record Key(long seed, String dimension, String generator, String settings, int minY, int height,
               int cellWidth, int cellHeight, int seaLevel, boolean legacyRandom, double above, double below) {}

    private final Path marker;
    private final Path exactMarker;
    private final byte[] identity;

    GradeSamplerCache(Path save, Key key) {
        String dimension = key.dimension().replace(':', '_').replace('/', '_');
        marker = save.resolve("streamsreflowing").resolve(dimension).resolve("grade-reference-v1.txt");
        exactMarker = marker.resolveSibling("grade-form-exact-v1.txt");
        String runtime = System.getProperty("os.arch") + "/" + Runtime.version().feature()
                + "/" + Runtime.getRuntime().availableProcessors();
        identity = key.settings().isEmpty() ? null : (runtime + "\n" + key).getBytes(StandardCharsets.UTF_8);
    }

    boolean useReference() {
        if (identity == null || Boolean.getBoolean("streamsreflowing.prepdiag")) return false;
        return matches(marker, identity);
    }

    boolean hasExactEvidence() {
        return identity != null && !Boolean.getBoolean("streamsreflowing.prepdiag")
                && Integer.getInteger("streamsreflowing.iraudit", 0) <= 0
                && Files.isRegularFile(exactMarker);
    }

    boolean canReuseExact(String inputs, boolean[] ocean) {
        return matches(exactMarker, exactIdentity(inputs, ocean));
    }

    void invalidateExact() {
        try {
            Files.deleteIfExists(exactMarker);
        } catch (IOException failure) {
            Constants.LOG.debug("Cannot invalidate river sampler decision", failure);
        }
    }

    void rememberExact(String inputs, boolean[] ocean, GradeSamplerCalibration.Verdict verdict) {
        if (identity == null || inputs == null || verdict.reason() != GradeSamplerCalibration.Reason.ACCEPTED || verdict.above() != 0
                || verdict.below() != 0 || verdict.land() + verdict.ocean() != ocean.length) return;
        save(exactMarker, exactIdentity(inputs, ocean));
    }

    private byte[] exactIdentity(String inputs, boolean[] ocean) {
        var hash = Hashing.sha256().newHasher().putBytes(identity).putChar('\n').putUnencodedChars(inputs);
        for (boolean skipped : ocean) hash.putBoolean(skipped);
        return hash.hash().toString().getBytes(StandardCharsets.UTF_8);
    }

    private static boolean matches(Path marker, byte[] identity) {
        try {
            if (!Files.isRegularFile(marker) || Files.size(marker) != identity.length) return false;
            try (var stream = Files.newInputStream(marker)) {
                return Arrays.equals(identity, stream.readNBytes(identity.length + 1));
            }
        } catch (IOException failure) {
            Constants.LOG.debug("Cannot read river sampler decision", failure);
            return false;
        }
    }

    void remember(GradeSamplerCalibration.Reason first, GradeSamplerCalibration.Reason retry) {
        if (identity == null || first != GradeSamplerCalibration.Reason.NO_SPEEDUP
                || retry != GradeSamplerCalibration.Reason.NO_SPEEDUP) return;
        save(marker, identity);
    }

    private static void save(Path marker, byte[] identity) {
        try {
            Files.createDirectories(marker.getParent());
            Path temp = Files.createTempFile(marker.getParent(), "grade-sampler-", ".tmp");
            try {
                Files.write(temp, identity);
                Files.move(temp, marker, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException failure) {
            Constants.LOG.debug("Cannot save river sampler decision", failure);
        }
    }
}
