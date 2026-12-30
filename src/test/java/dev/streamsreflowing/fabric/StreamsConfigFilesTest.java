package dev.streamsreflowing.fabric;

import dev.streamsreflowing.compat.streamscontrol.StreamsPrewarmConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class StreamsConfigFilesTest {
    @TempDir Path directory;

    @Test void prewarmSaveKeepsUneditedSwitchesAndReopensCanonicalEdits() throws IOException {
        Path file = directory.resolve(StreamsPrewarmConfig.FILE_NAME);
        String original = "# existing pack\nenabled=0\nruntimeEnabled=1\n";
        Files.writeString(file, original);
        StreamsConfigFiles.write(directory, Map.of("startupRadiusChunks", "90"));
        assertEquals(original + "startupRadiusChunks=90\n", Files.readString(file));
        var before = StreamsConfigFiles.read(directory);
        assertFalse(StreamsConfigFiles.readFlag("enabled", before.get("enabled"), true));
        assertFalse(StreamsConfigFiles.readFlag("runtimeEnabled", before.get("runtimeEnabled"), true));
        StreamsConfigFiles.write(directory, Map.of("enabled", "true"));
        var after = StreamsConfigFiles.read(directory);
        assertTrue(StreamsConfigFiles.readFlag("enabled", after.get("enabled"), true));
        assertEquals("1", after.get("runtimeEnabled"));
        assertFalse(StreamsConfigFiles.readFlag("runtimeEnabled", after.get("runtimeEnabled"), true));
        StreamsConfigFiles.write(directory, Map.of("enabled", "false", "runtimeEnabled", "true"));
        assertEquals("# existing pack\nenabled=false\nruntimeEnabled=true\nstartupRadiusChunks=90\n",
                Files.readString(file));
        var reopened = StreamsConfigFiles.read(directory);
        assertFalse(StreamsConfigFiles.readFlag("enabled", reopened.get("enabled"), true));
        assertTrue(StreamsConfigFiles.readFlag("runtimeEnabled", reopened.get("runtimeEnabled"), true));
    }

    @Test void legacySamplerOptionDoesNotChangeRadiusOrHeightLimit() throws IOException {
        Path file = directory.resolve(StreamsPrewarmConfig.FILE_NAME);
        Files.writeString(file, "gpuTerrainSampling=true\nmaxRiverPlanY=140\nstartupRadiusChunks=177\n");
        var settings = StreamsConfigFiles.read(directory);
        assertFalse(settings.containsKey("gpuTerrainSampling"));
        assertEquals("140", settings.get("maxRiverPlanY"));
        assertEquals("177", settings.get("startupRadiusChunks"));
        StreamsConfigFiles.write(directory, Map.of("startupRadiusChunks", "200"));
        assertEquals("140", StreamsConfigFiles.read(directory).get("maxRiverPlanY"));
        assertEquals("200", StreamsConfigFiles.read(directory).get("startupRadiusChunks"));
    }

    @Test void openingAndCancellingDoNotCreateOrMigrateFiles() throws IOException {
        assertTrue(StreamsConfigFiles.read(directory).isEmpty());
        StreamsConfigFiles.write(directory, Map.of());
        try (var contents = Files.list(directory)) {
            assertEquals(0, contents.count());
        }
        Path file = directory.resolve(StreamsConfigFabric.FILE_NAME);
        String legacy = "qualityPreset=HIGH\nvegetation=-1\n";
        Files.writeString(file, legacy);
        assertEquals("HIGH", StreamsConfigFiles.read(directory).get("terrainAccuracyLevel"));
        assertEquals(legacy, Files.readString(file));
        StreamsConfigFabric.refreshComments(file, StreamsConfigFabric.defaultFileContents());
        assertEquals("HIGH", StreamsConfigFiles.read(directory).get("terrainAccuracyLevel"));
        assertFalse(Files.readString(file).contains("qualityPreset="));
        Files.writeString(file, legacy + "terrainAccuracyLevel=LOW\n");
        StreamsConfigFabric.refreshComments(file, StreamsConfigFabric.defaultFileContents());
        assertEquals("LOW", StreamsConfigFiles.read(directory).get("terrainAccuracyLevel"));
    }

    @Test void saveChangesOnlyTheCorrectPropertiesAndPreservesExternalEdits() throws IOException {
        Path common = directory.resolve(StreamsConfigFabric.FILE_NAME);
        Path client = directory.resolve(StreamsConfigFabric.FILE_NAME_CLIENT);
        Path prewarm = directory.resolve(StreamsPrewarmConfig.FILE_NAME);
        Files.writeString(common, "# 用户注释\r\n generateStreams = true\r\ngenerateStreams:true\r\nextra=1\r\n");
        Files.writeString(client, "streamBubbles=1\n");
        Files.writeString(prewarm, "# 保留\nruntimeStrideChunks=128\nstartupSamplerThreads=0\n");
        StreamsConfigFiles.read(directory);
        Files.writeString(common, Files.readString(common).replace("extra=1", "extra=2"));
        StreamsConfigFiles.write(directory, Map.of("generateStreams", "false", "streamBubbles", "0", "maxRiverPlanY", "-9"));
        assertEquals("# 用户注释\r\ngenerateStreams=false\r\ngenerateStreams=false\r\nextra=2\r\n", Files.readString(common));
        assertEquals("streamBubbles=0\n", Files.readString(client));
        assertEquals("# 保留\nruntimeStrideChunks=128\nstartupSamplerThreads=0\nmaxRiverPlanY=-9\n", Files.readString(prewarm));
        assertEquals("-9", StreamsConfigFiles.read(directory).get("maxRiverPlanY"));
    }

    @Test void failureToReadOneFileDoesNotPublishEarlierChanges() throws IOException {
        Path common = directory.resolve(StreamsConfigFabric.FILE_NAME);
        Files.writeString(common, "generateLakes=true\n");
        Files.createDirectory(directory.resolve(StreamsPrewarmConfig.FILE_NAME));
        assertThrows(IOException.class, () -> StreamsConfigFiles.write(directory,
                Map.of("generateLakes", "false", "enabled", "false")));
        assertEquals("generateLakes=true\n", Files.readString(common));
    }
}
