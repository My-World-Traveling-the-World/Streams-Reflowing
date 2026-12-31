package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.Constants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

/** 只允许复用基准采样选择。任何加速候选仍须重新通过精度和速度校准。 */
final class GradeSamplerCache {
    record Key(long seed, String dimension, String generator, String settings, int minY, int height,
               int cellWidth, int cellHeight, int seaLevel, boolean legacyRandom, double above, double below) {}

    private final Path marker;
    private final byte[] identity;

    GradeSamplerCache(Path save, Key key) {
        String dimension = key.dimension().replace(':', '_').replace('/', '_');
        marker = save.resolve("streamsreflowing").resolve(dimension).resolve("grade-reference-v1.txt");
        String runtime = System.getProperty("os.arch") + "/" + Runtime.version().feature()
                + "/" + Runtime.getRuntime().availableProcessors();
        identity = key.settings().isEmpty() ? null : (runtime + "\n" + key).getBytes(StandardCharsets.UTF_8);
    }

    boolean useReference() {
        if (identity == null || Boolean.getBoolean("streamsreflowing.prepdiag")) return false;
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
        try {
            Files.createDirectories(marker.getParent());
            Path temp = Files.createTempFile(marker.getParent(), "grade-reference-", ".tmp");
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
