package net.ledok.npcsld.dialog;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.ledok.npcsld.NpcsLd;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Server-side translations for the {@code {t:...}} dialog placeholder, so a server can localize its
 * dialogs without every player installing a resource pack (the same idea as FTB Quests' server-held quest
 * translations). Two sources, per locale:
 * <ul>
 *   <li>datapacks: {@code data/<ns>/npc_lang/<locale>.json}, any number of namespaces, merged;</li>
 *   <li>the local folder {@code config/npcs_ld/lang/<locale>.json} — no datapack needed, re-read by
 *       {@code /npcs_ld dialogs reload}, and where the editor's "extract to lang key" writes. It wins
 *       over datapacks.</li>
 * </ul>
 * Keys are matched against each player's own client language, falling back to {@code en_us}. A key the
 * server does not know is sent as an ordinary translatable component instead, so client resource packs
 * still work; when both know it, the server wins. Values are Markdown (see {@link net.ledok.vectorlib.text.MarkdownText}),
 * so one key can hold a whole styled line; {@link #lookupText} parses each value once.
 */
public final class ServerLang extends SimpleJsonResourceReloadListener {
    public static final String FOLDER = "npc_lang";
    private static final String FALLBACK = "en_us";

    private static final ServerLang INSTANCE = new ServerLang();

    /** locale → key → text. {@code datapack} rebuilt on datapack reload, {@code local} from the config folder. */
    private volatile Map<String, Map<String, String>> datapack = Map.of();
    private volatile Map<String, Map<String, String>> local = Map.of();
    private volatile @Nullable Path localDir;
    /** Parsed values, keyed by the value string; cleared whenever a table is reloaded. */
    private final java.util.concurrent.ConcurrentHashMap<String, net.minecraft.network.chat.Component> parsed = new java.util.concurrent.ConcurrentHashMap<>();

    private ServerLang() {
        super(DialogManager.GSON, FOLDER);
    }

    public static ServerLang get() { return INSTANCE; }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        Map<String, Map<String, String>> out = new HashMap<>();
        files.forEach((id, json) -> {
            if (!json.isJsonObject()) {
                NpcsLd.LOGGER.warn("Ignoring npc_lang file {}: not a JSON object", id);
                return;
            }
            readInto(out, id.getPath(), json.getAsJsonObject());
        });
        datapack = Map.copyOf(out);
        parsed.clear();
        if (!out.isEmpty()) NpcsLd.LOGGER.info("Loaded npc_lang tables for {} locale(s) from datapacks", out.size());
    }

    /** {@code config/npcs_ld/lang}; null (server stopping) drops the local tables. */
    public void setLocalDir(@Nullable Path dir) {
        localDir = dir;
        if (dir == null) local = Map.of();
    }

    /** Re-read {@code config/npcs_ld/lang/<locale>.json}. Called at server start and by the reload command. */
    public synchronized void reloadLocal() {
        Path dir = localDir;
        Map<String, Map<String, String>> out = new HashMap<>();
        if (dir != null && Files.isDirectory(dir)) {
            try (Stream<Path> files = Files.list(dir)) {
                files.filter(p -> p.getFileName().toString().endsWith(".json")).forEach(p -> {
                    String locale = p.getFileName().toString();
                    locale = locale.substring(0, locale.length() - ".json".length());
                    try {
                        JsonElement json = DialogManager.GSON.fromJson(Files.readString(p), JsonElement.class);
                        if (json != null && json.isJsonObject()) readInto(out, locale, json.getAsJsonObject());
                        else NpcsLd.LOGGER.warn("Ignoring local npc_lang file {}: not a JSON object", p);
                    } catch (Exception e) {
                        NpcsLd.LOGGER.error("Failed to read local npc_lang file {}", p, e);
                    }
                });
            } catch (IOException e) {
                NpcsLd.LOGGER.error("Failed to list local npc_lang folder {}", dir, e);
            }
        }
        local = Map.copyOf(out);
        parsed.clear();
        if (!out.isEmpty()) NpcsLd.LOGGER.info("Loaded npc_lang tables for {} locale(s) from {}", out.size(), dir);
    }

    /**
     * Write one entry into {@code config/npcs_ld/lang/<locale>.json} (created if missing, other entries
     * kept, sorted) and into the live table — the editor's "extract text to lang key".
     */
    public synchronized void putLocal(String locale, String key, String value) throws IOException {
        Path dir = localDir;
        if (dir == null) throw new IOException("server is not running");
        Files.createDirectories(dir);
        Path file = dir.resolve(locale.toLowerCase(Locale.ROOT) + ".json");
        JsonObject obj = new JsonObject();
        if (Files.exists(file)) {
            JsonElement existing = DialogManager.GSON.fromJson(Files.readString(file), JsonElement.class);
            if (existing != null && existing.isJsonObject()) obj = existing.getAsJsonObject();
        }
        obj.addProperty(key, value);
        JsonObject sorted = new JsonObject();
        obj.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> sorted.add(e.getKey(), e.getValue()));
        net.ledok.npcsld.util.LocalFiles.write(file, DialogManager.GSON.toJson(sorted) + "\n");
        reloadLocal();
    }

    /** The text for {@code key} in this player's client language (else en_us), if the server knows it. */
    public Optional<String> lookup(ServerPlayer player, String key) {
        Map<String, Map<String, String>> l = local, d = datapack;
        if (l.isEmpty() && d.isEmpty()) return Optional.empty();
        String locale = player.clientInformation().language().toLowerCase(Locale.ROOT);
        String value = value(l, locale, key);
        if (value == null) value = value(d, locale, key);
        if (value == null && !FALLBACK.equals(locale)) {
            value = value(l, FALLBACK, key);
            if (value == null) value = value(d, FALLBACK, key);
        }
        return Optional.ofNullable(value);
    }

    /** {@link #lookup} parsed as Markdown; each distinct value is parsed once until the tables reload. */
    public Optional<net.minecraft.network.chat.Component> lookupText(ServerPlayer player, String key) {
        return lookup(player, key).map(v -> parsed.computeIfAbsent(v, net.ledok.vectorlib.text.MarkdownText::parse));
    }

    /**
     * Every key the server knows, each resolved the way {@link #lookup} resolves it for {@code locale}: the local
     * folder over datapacks, the locale over en_us. Sorted by key. The editor's {@code {t:}} picker shows this.
     */
    public Map<String, String> tableFor(String locale) {
        Map<String, Map<String, String>> l = local, d = datapack;
        String loc = locale.toLowerCase(Locale.ROOT);
        Map<String, String> out = new java.util.TreeMap<>();
        putAll(out, d, FALLBACK);
        putAll(out, l, FALLBACK);
        if (!FALLBACK.equals(loc)) {
            putAll(out, d, loc);
            putAll(out, l, loc);
        }
        return out;
    }

    public Map<String, String> tableFor(ServerPlayer player) {
        return tableFor(player.clientInformation().language());
    }

    private static void putAll(Map<String, String> out, Map<String, Map<String, String>> tables, String locale) {
        Map<String, String> t = tables.get(locale);
        if (t != null) out.putAll(t);
    }

    private static @Nullable String value(Map<String, Map<String, String>> tables, String locale, String key) {
        Map<String, String> t = tables.get(locale);
        return t != null ? t.get(key) : null;
    }

    private static void readInto(Map<String, Map<String, String>> out, String locale, JsonObject obj) {
        Map<String, String> table = out.computeIfAbsent(locale.toLowerCase(Locale.ROOT), l -> new LinkedHashMap<>());
        for (var e : obj.entrySet()) {
            if (e.getValue().isJsonPrimitive()) table.put(e.getKey(), e.getValue().getAsString());
        }
    }
}
