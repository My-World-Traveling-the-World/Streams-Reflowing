package dev.streamsreflowing.compat.streamscontrol.client;

import dev.streamsreflowing.compat.streamscontrol.StreamsPrewarmConfig;
import dev.streamsreflowing.core.config.QualityPreset;
import dev.streamsreflowing.fabric.StreamsConfigFiles;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static dev.streamsreflowing.compat.streamscontrol.client.StreamsConfigDraft.Group.*;
import static dev.streamsreflowing.compat.streamscontrol.client.StreamsConfigDraft.Kind.*;

/** One editable value per property. Quick access, search and categories share these same fields. */
final class StreamsConfigDraft {
    enum Group {
        QUICK(27), WATER(0), CHANNEL(5), BIOMES(2), FLOW(17), PERFORMANCE(10), EFFECTS(15), COMPAT(9);

        final int icon;

        Group(int icon) {
            this.icon = icon;
        }
    }

    enum Kind { FLAG, CHOICE, LIST, INTEGER, DECIMAL, PLATE }

    private static final Map<String, String> DEFAULTS = StreamsConfigFiles.defaults();
    private static final Pattern DECIMAL_INPUT = Pattern.compile("[+-]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?");
    private static final Pattern ID = Pattern.compile("(?:[a-z0-9_.-]+:)?[a-z0-9_./-]+");
    private static final Pattern MOD = Pattern.compile("[a-z0-9_.-]+(?::\\*)?");
    private static final List<String> QUICK_KEYS = List.of("generateStreams", "generateLakes",
            "terrainAccuracyLevel", "maxRiverPlanY", "startupRadiusChunks", "runtimeEnabled");
    private final Map<String, Field> fields = new LinkedHashMap<>();

    StreamsConfigDraft(Map<String, String> saved) {
        flag(WATER, "generateStreams");
        flag(WATER, "generateLakes");
        choice(WATER, "terrainAccuracyLevel", Arrays.stream(QualityPreset.values()).map(Enum::name).toArray(String[]::new));
        var height = StreamsPrewarmConfig.RIVER_PLAN_Y;
        integer(WATER, "maxRiverPlanY", height.min(), height.max(), "blocks");
        add(WATER, "plateSize", PLATE, 256, 8192, "blocks", List.of());
        choice(WATER, "riverDrainageSize", "1", "2", "3");
        integer(WATER, "minStreamLength", 0, 2000, "blocks");
        decimal(WATER, "lakeMinArea", 0, Double.MAX_VALUE, "area");
        decimal(WATER, "lakeMaxArea", 0, Double.MAX_VALUE, "area");
        decimal(WATER, "wetnessMultiplier", 0, Double.MAX_VALUE, "");
        decimal(WATER, "wetnessDryFloor", 0, Double.MAX_VALUE, "");
        decimal(WATER, "growDensity", 0.1, 2, "");
        flag(WATER, "connectNearbyWater");
        integer(WATER, "connectRadius", 8, Integer.MAX_VALUE, "blocks");

        decimal(CHANNEL, "widthScale", 0, Double.MAX_VALUE, "");
        decimal(CHANNEL, "baseWidth", 0, Double.MAX_VALUE, "blocks");
        decimal(CHANNEL, "maxWidth", 0, Double.MAX_VALUE, "blocks");
        decimal(CHANNEL, "meanderStrength", 0, Double.MAX_VALUE, "");
        decimal(CHANNEL, "streamDepth", 0, Double.MAX_VALUE, "");
        flag(CHANNEL, "containmentBerm");
        flag(CHANNEL, "customBanks");
        flag(CHANNEL, "spillOverWater");
        flag(CHANNEL, "spillOnStreamsOnly");

        choice(BIOMES, "rebiomeStreams", "0", "1", "2");
        choice(BIOMES, "rebiomeLakes", "0", "1", "2");
        choice(BIOMES, "vegetation", "-1", "0", "1", "2");
        choice(BIOMES, "allWaterFlora", "-1", "0", "1", "2");
        choice(BIOMES, "allWaterBanks", "-1", "0", "1", "2");
        choice(BIOMES, "underwaterFlora", "-1", "0", "1", "2", "3");
        integer(BIOMES, "floraRadius", 1, Integer.MAX_VALUE, "blocks");
        integer(BIOMES, "biomeBoostPercent", 0, 100, "percent");
        integer(BIOMES, "bankGrassPercent", 0, 100, "percent");
        integer(BIOMES, "underwaterFloraPercent", 0, 100, "percent");
        list(BIOMES, "biomeBoostBlacklist");
        list(BIOMES, "streamBiomeBlacklist");
        list(BIOMES, "underwaterFloraBiomeBlacklist");
        list(BIOMES, "outletBiomes");

        flag(FLOW, "boatsFloatOnFlowingWater");
        flag(FLOW, "waterMobsIgnoreFlow");
        flag(FLOW, "vanillaWaterFlow");
        flag(FLOW, "flowVanillaRivers");
        flag(FLOW, "legacyStreamFluid");
        list(FLOW, "mobsHoldInCurrent");
        list(FLOW, "mobsDriftInCurrent");
        decimal(FLOW, "itemDriftSpeed", 0, Double.MAX_VALUE, "speed");
        decimal(FLOW, "vesselDriftSpeed", 0, Double.MAX_VALUE, "speed");

        int processors = Runtime.getRuntime().availableProcessors();
        int radius = StreamsPrewarmConfig.MAX_PREWARM_RADIUS_CHUNKS;
        var ticks = StreamsPrewarmConfig.SCAN_TICKS;
        flag(PERFORMANCE, "enabled");
        integer(PERFORMANCE, "startupRadiusChunks", 0, radius, "chunks");
        flag(PERFORMANCE, "runtimeEnabled");
        integer(PERFORMANCE, "runtimeRadiusChunks", 0, radius, "chunks");
        integer(PERFORMANCE, "runtimeStrideChunks", 1, radius, "chunks");
        integer(PERFORMANCE, "runtimeScanIntervalTicks", ticks.min(), ticks.max(), "ticks");
        integer(PERFORMANCE, "startupSamplerThreads", 0, processors, "threads");
        integer(PERFORMANCE, "startupPlateWorkers", 0, Math.min(12, processors), "count");
        integer(PERFORMANCE, "runtimeSamplerThreads", 1, Math.min(8, processors), "threads");
        flag(PERFORMANCE, "fastChunkLoading");

        choice(EFFECTS, "streamBubbles", "0", "1", "2");
        decimal(EFFECTS, "waterAmbience", 0, 2, "factor");
        integer(EFFECTS, "maxStreamParticlesPerTick", 0, Integer.MAX_VALUE, "count");
        integer(EFFECTS, "streamParticleScanRadius", 0, 512, "blocks");
        flag(EFFECTS, "particlesOnVanillaWater");
        flag(EFFECTS, "streamDebris");
        decimal(EFFECTS, "particleSize", .05, 8, "factor");
        decimal(EFFECTS, "particleDensity", 0, 8, "factor");

        flag(COMPAT, "loadingNotice");
        flag(COMPAT, "welcomeMessage");
        flag(COMPAT, "reterraforgedCompat");
        choice(COMPAT, "physicsModWater", "0", "1");
        flag(COMPAT, "bakedFluidWhenFlowingFluids");
        flag(COMPAT, "forceBakedFluid");

        fields.forEach((key, field) -> field.load(saved.get(key)));
    }

    private void flag(Group group, String key) {
        add(group, key, FLAG, 0, 0, "", List.of("false", "true"));
    }

    private void choice(Group group, String key, String... values) {
        add(group, key, CHOICE, 0, 0, "", List.of(values));
    }

    private void list(Group group, String key) {
        add(group, key, LIST, 0, 0, "", List.of());
    }

    private void integer(Group group, String key, int min, int max, String unit) {
        add(group, key, INTEGER, min, max, unit, List.of());
    }

    private void decimal(Group group, String key, double min, double max, String unit) {
        add(group, key, DECIMAL, min, max, unit, List.of());
    }

    private void add(Group group, String key, Kind kind, double min, double max, String unit, List<String> choices) {
        fields.put(key, new Field(group, key, kind, min, max, unit, choices));
    }

    List<Field> all() {
        return List.copyOf(fields.values());
    }

    List<Field> group(Group group) {
        if (group == QUICK) return QUICK_KEYS.stream().map(fields::get).toList();
        return fields.values().stream().filter(field -> field.group == group).toList();
    }

    String effectiveValue(Field field) {
        if (field.invalid()) return "";
        if (field.key.equals("runtimeEnabled") && field.value.equals("true")
                && ("false".equals(fields.get("enabled").value) || "0".equals(fields.get("runtimeRadiusChunks").value))) {
            return "false";
        }
        if (field.key.equals("runtimeStrideChunks")) {
            Field radius = fields.get("runtimeRadiusChunks");
            if (!radius.invalid() && Integer.parseInt(radius.value) > 0
                    && Integer.parseInt(radius.value) < Integer.parseInt(field.value)) return radius.value;
        }
        if (!field.value.equals("-1") && !field.value.equals("auto")) return "";
        QualityPreset preset = QualityPreset.valueOf(fields.get("terrainAccuracyLevel").value);
        return switch (field.key) {
            case "plateSize" -> Integer.toString(preset.plateScale);
            case "connectRadius" -> "24";
            case "vegetation" -> Integer.toString(preset.vegetation);
            case "allWaterFlora" -> Integer.toString(preset.allWaterFlora);
            case "allWaterBanks" -> Integer.toString(preset.allWaterBanks);
            case "underwaterFlora" -> Integer.toString(preset.underwaterFlora);
            default -> "";
        };
    }

    Map<String, String> changes() {
        Map<String, String> changes = new LinkedHashMap<>();
        for (Field field : fields.values()) {
            if (field.invalid()) throw new IllegalStateException("Invalid value for " + field.key);
            if (field.changed()) changes.put(field.key, field.value);
        }
        return changes;
    }

    static final class Field {
        final Group group;
        final String key;
        final Kind kind;
        final double min;
        final double max;
        final String unit;
        final List<String> choices;
        final String defaultValue;
        private String original;
        private String value;
        private String input;

        private Field(Group group, String key, Kind kind, double min, double max, String unit, List<String> choices) {
            this.group = group;
            this.key = key;
            this.kind = kind;
            this.min = min;
            this.max = max;
            this.unit = unit;
            this.choices = choices;
            defaultValue = Objects.requireNonNull(parse(DEFAULTS.get(key), true), key);
        }

        private void load(String saved) {
            if (kind == FLAG) {
                original = Boolean.toString(StreamsConfigFiles.readFlag(key, saved, Boolean.parseBoolean(defaultValue)));
            } else {
                String parsed = saved == null ? null : parse(saved, true);
                original = parsed == null ? defaultValue : parsed;
            }
            set(original);
        }

        String input() {
            return input;
        }

        void set(String text) {
            input = text;
            value = parse(text, false);
        }

        void reset() {
            set(defaultValue);
        }

        boolean changed() {
            return !original.equals(value);
        }

        boolean atDefault() {
            return defaultValue.equals(value);
        }

        boolean invalid() {
            return value == null;
        }

        private String parse(String text, boolean loading) {
            String trimmed = text.trim();
            if (kind == LIST) return normalizeList(trimmed);
            if (kind == FLAG || kind == CHOICE) {
                if (key.equals("rebiomeStreams") || key.equals("rebiomeLakes") || key.equals("physicsModWater")) {
                    if (trimmed.equalsIgnoreCase("false")) return "0";
                    if (trimmed.equalsIgnoreCase("true")) return key.equals("physicsModWater") ? "1" : "2";
                }
                for (String choice : choices) {
                    if (trimmed.equalsIgnoreCase(choice)) return choice;
                }
                return null;
            }
            if (kind == PLATE && (trimmed.equalsIgnoreCase("auto") || trimmed.equals("-1"))) return "auto";
            if (key.equals("connectRadius") && trimmed.equals("-1")) return "-1";
            try {
                if (kind == DECIMAL && !DECIMAL_INPUT.matcher(trimmed).matches()) return null;
                double number = kind == DECIMAL ? Double.parseDouble(trimmed) : Integer.parseInt(trimmed);
                if (!Double.isFinite(number)) return null;
                if (loading && kind == PLATE && number < 0) return "auto";
                if (loading && key.equals("connectRadius") && number < min) return "-1";
                if (loading) number = Math.clamp(number, min, max);
                if (number < min || number > max) return null;
                return kind == DECIMAL ? Double.toString(number) : Integer.toString((int) number);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }

        String step(int direction) {
            String current = invalid() ? defaultValue : value;
            if (current.equals("auto")) return direction > 0 ? "256" : "auto";
            if (kind == PLATE && current.equals("256") && direction < 0) return "auto";
            if (key.equals("connectRadius")) {
                if (current.equals("-1")) return direction > 0 ? "8" : "-1";
                if (current.equals("8") && direction < 0) return "-1";
            }
            double number = Double.parseDouble(current);
            if (kind != DECIMAL) return Integer.toString((int) Math.clamp(number + direction, min, max));
            BigDecimal step = BigDecimal.valueOf(Math.abs(number) < .1 ? .01 : .1);
            BigDecimal next = new BigDecimal(current).add(direction > 0 ? step : step.negate());
            return Double.toString(Math.clamp(next.doubleValue(), min, max));
        }

        String normalizeList(String text) {
            return Arrays.stream(text.split("[,，\\r\\n]")).map(String::trim)
                    .filter(s -> !s.isEmpty()).distinct().collect(Collectors.joining(","));
        }

        String invalidEntry(String text) {
            for (String item : normalizeList(text).split(",")) {
                if (item.isEmpty()) continue;
                if (validEntry(item)) continue;
                return item;
            }
            return "";
        }

        private boolean validEntry(String item) {
            if (key.equals("mobsHoldInCurrent") || key.equals("mobsDriftInCurrent")) {
                return ID.matcher(item.toLowerCase(Locale.ROOT)).matches();
            }
            if (item.startsWith("#")) {
                return !key.equals("biomeBoostBlacklist") && ID.matcher(item.substring(1)).matches();
            }
            if (key.equals("outletBiomes") || item.contains(":") && !item.endsWith(":*")) {
                return ID.matcher(item).matches();
            }
            return MOD.matcher(item).matches();
        }
    }
}
