package net.ledok.npcsld.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import net.ledok.npcsld.NpcsLd;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The config / world folders every local registry reads: JSON files named by their path under the folder.
 * One implementation so dialogs, presets, styles and poses cannot disagree about subfolders or separators.
 */
public final class LocalFiles {
    private LocalFiles() {}

    /**
     * Every {@code *.json} under {@code dir}, sorted, keyed by its path relative to {@code dir} without the
     * extension and with {@code /} separators — {@code quests/mayor.json} → {@code quests/mayor}.
     * A missing folder is simply empty.
     */
    public static Map<String, Path> scanJson(Path dir, boolean recursive) {
        Map<String, Path> out = new LinkedHashMap<>();
        if (dir == null || !Files.isDirectory(dir)) return out;
        try (Stream<Path> s = recursive ? Files.walk(dir) : Files.list(dir)) {
            s.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(".json")).sorted().forEach(p -> {
                String rel = dir.relativize(p).toString().replace('\\', '/');
                out.put(rel.substring(0, rel.length() - ".json".length()), p);
            });
        } catch (IOException e) {
            NpcsLd.LOGGER.error("Failed to scan {}", dir, e);
        }
        return out;
    }

    /**
     * The file {@code name} has under {@code dir}. A name comes from whoever is editing, and an id may well hold
     * {@code ..}: one that leads out of the folder is refused.
     */
    public static Path file(Path dir, String name) throws IOException {
        Path root = dir.toAbsolutePath().normalize();
        try {
            Path file = root.resolve(name + ".json").normalize();
            if (file.startsWith(root)) return file;
        } catch (InvalidPathException ignored) { /* the same answer */ }
        throw new IOException("'" + name + "' is no name for a file under " + dir.getFileName());
    }

    /** Write {@code file} in one go: whatever happens meanwhile, it holds the old text or the new one, never half of it. */
    public static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Path next = file.resolveSibling(file.getFileName() + ".new");
        Files.writeString(next, text, StandardCharsets.UTF_8);
        ModData.replace(next, file);
    }

    /**
     * Keep a copy of {@code file} beside it before it is written over: {@code <name>.json.<why>-<time>}, which is no
     * {@code .json} and so isn't read. Empty when there is no such file.
     */
    public static Optional<Path> keepCopy(Path file, String why) throws IOException {
        if (!Files.isRegularFile(file)) return Optional.empty();
        Path copy = file.resolveSibling(file.getFileName() + "." + why + "-" + System.currentTimeMillis());
        Files.copy(file, copy);
        NpcsLd.LOGGER.warn("{} is kept as {}", file, copy.getFileName());
        return Optional.of(copy);
    }

    /** Parse a hand-edited file leniently (comments, trailing commas, unquoted keys); logs and empties on failure. */
    public static Optional<JsonElement> readLenient(Path file) {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonReader jr = new JsonReader(reader);
            jr.setLenient(true);
            return Optional.of(JsonParser.parseReader(jr));
        } catch (IOException | RuntimeException e) {
            NpcsLd.LOGGER.error("Failed to read {}", file, e);
            return Optional.empty();
        }
    }
}
