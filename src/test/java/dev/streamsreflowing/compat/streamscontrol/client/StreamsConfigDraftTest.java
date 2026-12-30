package dev.streamsreflowing.compat.streamscontrol.client;

import com.google.gson.JsonParser;
import dev.streamsreflowing.compat.streamscontrol.client.StreamsConfigDraft.Field;
import dev.streamsreflowing.compat.streamscontrol.client.StreamsConfigDraft.Group;
import dev.streamsreflowing.fabric.StreamsConfigFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StreamsConfigDraftTest {
    @Test void prewarmFlagsUseTheServiceInterpretationOfExplicitValues() {
        var defaults = new StreamsConfigDraft(Map.of());
        for (String key : List.of("enabled", "runtimeEnabled")) {
            assertEquals("true", field(defaults, key).input());
            for (String raw : List.of("0", "1", "", "  ", "yes", "invalid", "FALSE", " false ", " TrUe ", "true")) {
                var draft = new StreamsConfigDraft(Map.of(key, raw));
                Field flag = field(draft, key);
                boolean expected = raw.trim().equalsIgnoreCase("true");
                assertEquals(Boolean.toString(expected), flag.input(), key + "=" + raw);
                assertTrue(draft.changes().isEmpty());
                flag.set(Boolean.toString(!expected));
                assertEquals(Map.of(key, Boolean.toString(!expected)), draft.changes());
                var reopened = new StreamsConfigDraft(draft.changes());
                assertEquals(flag.input(), field(reopened, key).input());
                assertTrue(reopened.changes().isEmpty());
                flag.reset();
                assertEquals(expected ? Map.of() : Map.of(key, "true"), draft.changes());
            }
        }
    }

    @Test void commonAndClientFlagsKeepTheirOwnDefaultsForUnrecognizedValues() {
        for (String raw : List.of("", "0", "1", "yes", "invalid")) {
            var draft = new StreamsConfigDraft(Map.of("generateStreams", raw, "legacyStreamFluid", raw,
                    "loadingNotice", raw, "fastChunkLoading", raw));
            assertEquals("true", field(draft, "generateStreams").input());
            assertEquals("false", field(draft, "legacyStreamFluid").input());
            assertEquals("true", field(draft, "loadingNotice").input());
            assertEquals("true", field(draft, "fastChunkLoading").input());
            assertTrue(draft.changes().isEmpty());
        }
    }

    @Test void everyLoaderKeyHasOneEditorAndBothLanguages() throws IOException {
        var draft = new StreamsConfigDraft(Map.of());
        assertEquals(70, draft.all().size());
        assertEquals(StreamsConfigFiles.defaults().keySet(),
                draft.all().stream().map(field -> field.key).collect(Collectors.toSet()));
        assertTrue(draft.changes().isEmpty());
        assertTrue(draft.all().stream().allMatch(Field::atDefault));
        for (String locale : List.of("zh_cn", "en_us")) {
            Path path = Path.of("src/main/resources/assets/streamsreflowing/lang", locale + ".json");
            var entries = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            assertTrue(entries.has("streamsreflowing.configuration.prewarmSwitch"));
            for (Field field : draft.all()) {
                String key = "streamsreflowing.configuration." + field.key;
                assertTrue(entries.has(key), key);
                assertTrue(entries.has(key + ".help"), key);
                if (field.kind == StreamsConfigDraft.Kind.CHOICE) {
                    for (String value : field.choices) assertTrue(entries.has(key + ".choice." + value), key);
                }
            }
        }
    }

    @Test void quickEditsShareStateAndKeepAutomaticOverridesAndConfiguredStride() {
        var draft = new StreamsConfigDraft(Map.of("terrainAccuracyLevel", "potato", "plateSize", "-1",
                "runtimeRadiusChunks", "16", "runtimeStrideChunks", "128", "startupSamplerThreads", "0"));
        assertEquals(6, draft.group(Group.QUICK).size());
        Field preset = draft.group(Group.QUICK).get(2);
        assertSame(field(draft, "terrainAccuracyLevel"), preset);
        Field plate = field(draft, "plateSize");
        assertEquals("auto", plate.input());
        assertEquals("512", draft.effectiveValue(plate));
        assertEquals("0", draft.effectiveValue(field(draft, "vegetation")));
        assertEquals("16", draft.effectiveValue(field(draft, "runtimeStrideChunks")));
        preset.reset();
        assertEquals("768", draft.effectiveValue(plate));
        assertEquals("1", draft.effectiveValue(field(draft, "vegetation")));
        assertEquals(Map.of("terrainAccuracyLevel", "MEDIUM"), draft.changes());
        preset.set("POTATO");
        assertTrue(draft.changes().isEmpty());
        field(draft, "enabled").set("false");
        assertEquals("false", draft.effectiveValue(field(draft, "runtimeEnabled")));
        assertEquals(Map.of("enabled", "false"), draft.changes());
    }

    @Test void invalidNumbersBlockTheWholeSaveEvenAfterLeavingQuickAccess() {
        var draft = new StreamsConfigDraft(Map.of());
        Field height = field(draft, "maxRiverPlanY");
        height.set("-");
        assertTrue(draft.group(Group.WATER).stream().anyMatch(Field::invalid));
        assertThrows(IllegalStateException.class, draft::changes);
        height.set("-64");
        assertEquals("-64", height.step(-1));
        assertEquals("-64", draft.changes().get("maxRiverPlanY"));
        for (String key : List.of("startupSamplerThreads", "runtimeSamplerThreads", "startupPlateWorkers",
                "runtimeScanIntervalTicks", "runtimeRadiusChunks", "maxRiverPlanY", "streamParticleScanRadius",
                "waterAmbience", "particleSize", "particleDensity", "growDensity", "floraRadius")) {
            Field number = field(draft, key);
            number.set(Integer.toString((int) number.max + 1));
            assertTrue(number.invalid(), key);
            number.set(Integer.toString((int) number.max));
            assertFalse(number.invalid(), key);
            number.set(Integer.toString((int) number.min - 1));
            assertTrue(number.invalid(), key);
            number.reset();
        }
        Field wetness = field(draft, "wetnessMultiplier");
        for (String invalid : List.of("", ".", "NaN", "Infinity", "1e1000", "1d")) {
            wetness.set(invalid);
            assertTrue(wetness.invalid(), invalid);
        }
        wetness.set("1.000");
        assertTrue(draft.changes().isEmpty());
    }

    @Test void steppersSkipReservedGapsAndListsAcceptOnlySupportedSelectors() {
        var draft = new StreamsConfigDraft(Map.of());
        Field plate = field(draft, "plateSize");
        plate.set(plate.step(1));
        assertEquals("256", plate.input());
        assertEquals("auto", plate.step(-1));
        plate.set("255");
        assertTrue(plate.invalid());
        Field radius = field(draft, "connectRadius");
        radius.set(radius.step(1));
        assertEquals("8", radius.input());
        assertEquals("-1", radius.step(-1));
        radius.set("7");
        assertTrue(radius.invalid());
        Field biomes = field(draft, "streamBiomeBlacklist");
        String list = "#c:is_wet，mod:*\n minecraft:plains, mod:*, mod";
        assertEquals("#c:is_wet,mod:*,minecraft:plains,mod", biomes.normalizeList(list));
        assertEquals("", biomes.invalidEntry(list));
        assertEquals("mod:*", field(draft, "outletBiomes").invalidEntry(list));
        assertEquals("#c:is_wet", field(draft, "biomeBoostBlacklist").invalidEntry(list));
        assertEquals("#mob", field(draft, "mobsHoldInCurrent").invalidEntry("cow,#mob"));
        assertEquals("bad=value", biomes.invalidEntry("mod:swamp\nbad=value"));
    }

    private static Field field(StreamsConfigDraft draft, String key) {
        return draft.all().stream().filter(field -> field.key.equals(key)).findFirst().orElseThrow();
    }
}
