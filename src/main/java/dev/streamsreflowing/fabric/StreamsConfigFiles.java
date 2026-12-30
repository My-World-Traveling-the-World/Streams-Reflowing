package dev.streamsreflowing.fabric;

import dev.streamsreflowing.compat.streamscontrol.StreamsPrewarmConfig;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;

/** The loader templates determine both the default value and the file that owns each menu key. */
public enum StreamsConfigFiles {
    COMMON(StreamsConfigFabric.FILE_NAME, StreamsConfigFabric.defaultFileContents()),
    CLIENT(StreamsConfigFabric.FILE_NAME_CLIENT, StreamsConfigFabric.defaultClientFileContents()),
    PREWARM(StreamsPrewarmConfig.FILE_NAME, StreamsPrewarmConfig.DEFAULT_FILE);

    private final String filename;
    private final String template;
    private final Properties defaults = new Properties();

    StreamsConfigFiles(String filename, String template) {
        this.filename = filename;
        this.template = template;
        try {
            defaults.load(new StringReader(template));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    public static Map<String, String> defaults() {
        Map<String, String> result = new HashMap<>();
        for (var file : values()) {
            file.defaults.forEach((key, value) -> result.put((String) key, (String) value));
        }
        return Map.copyOf(result);
    }

    /** Use the owning loader's policy for old files, even for fastChunkLoading in the performance tab. */
    public static boolean readFlag(String key, String raw, boolean fallback) {
        if (PREWARM.defaults.containsKey(key)) return StreamsPrewarmConfig.parseSwitch(raw);
        return StreamsConfigFabric.parseBool(raw, fallback);
    }

    /** Read raw choices, including automatic overrides and a stride larger than the current radius. */
    public static Map<String, String> read(Path directory) throws IOException {
        Map<String, String> result = new HashMap<>();
        for (var file : values()) {
            Path path = directory.resolve(file.filename);
            Properties properties = new Properties();
            if (Files.notExists(path)) continue;
            try (var reader = Files.newBufferedReader(path)) {
                properties.load(reader);
            }
            if (file == COMMON && properties.containsKey("qualityPreset")) {
                properties.putIfAbsent("terrainAccuracyLevel", properties.getProperty("qualityPreset"));
            }
            for (String key : file.defaults.stringPropertyNames()) {
                if (properties.containsKey(key)) result.put(key, properties.getProperty(key));
            }
        }
        return result;
    }

    public static void save(Map<String, String> edits) throws IOException {
        if (edits.isEmpty()) return;
        // Keep the watcher and the prewarm service from reading the middle of a save.
        synchronized (StreamsConfigFabric.class) {
            synchronized (StreamsPrewarmConfig.class) {
                write(FabricLoader.getInstance().getConfigDir(), edits);
                if (!PREWARM.defaults.keySet().containsAll(edits.keySet())) {
                    StreamsConfigFabric.load();
                    StreamsConfigFabric.recordDigests();
                }
                if (edits.keySet().stream().anyMatch(PREWARM.defaults::containsKey)) {
                    StreamsPrewarmConfig.reload();
                }
            }
        }
    }

    static void write(Path directory, Map<String, String> edits) throws IOException {
        if (edits.isEmpty()) return;
        Files.createDirectories(directory);
        var pending = new LinkedHashMap<Path, String>();
        var previous = new HashMap<Path, String>();
        // Read the latest files so edits to other keys made while the menu was open survive.
        for (var file : values()) {
            Map<String, String> changes = new LinkedHashMap<>(edits);
            changes.keySet().retainAll(file.defaults.keySet());
            if (changes.isEmpty()) continue;
            Path path = directory.resolve(file.filename);
            String original = Files.notExists(path) ? null : Files.readString(path);
            previous.put(path, original);
            pending.put(path, patch(original == null ? file.template : original, changes));
        }
        var written = new ArrayList<Path>();
        try {
            for (var entry : pending.entrySet()) {
                replace(entry.getKey(), entry.getValue());
                written.add(entry.getKey());
            }
        } catch (IOException failure) {
            for (Path path : written) {
                try {
                    if (previous.get(path) == null) Files.deleteIfExists(path);
                    else replace(path, previous.get(path));
                } catch (IOException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
            throw failure;
        }
    }

    private static void replace(Path path, String contents) throws IOException {
        Path temp = Files.createTempFile(path.getParent(), path.getFileName().toString(), ".tmp");
        try {
            Files.writeString(temp, contents);
            try {
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static String patch(String text, Map<String, String> edits) {
        String newline = text.contains("\r\n") ? "\r\n" : "\n";
        for (var entry : edits.entrySet()) {
            String line = entry.getKey() + "=" + entry.getValue();
            // Replace all occurrences: Properties.load uses the last duplicate.
            Matcher match = Pattern.compile("(?m)^\\h*" + Pattern.quote(entry.getKey())
                    + "(?:\\h*[=:]|\\h+)(?:.*\\\\\\R)*.*$").matcher(text);
            if (match.find()) {
                text = match.replaceAll(Matcher.quoteReplacement(line));
            } else {
                if (!text.isEmpty() && !text.endsWith("\n")) text += newline;
                text += line + newline;
            }
        }
        return text;
    }
}
