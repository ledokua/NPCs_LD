package net.ledok.npcsld.client.dialog;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.vectorlib.platform.Services;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Client-side style registry. Two sources, the second shadowing the first:
 * <ol>
 *   <li>resource packs / mod jars: {@code assets/<ns>/npc_styles/*.json} → {@code <ns>:name}</li>
 *   <li>this client: {@code config/npcs_ld/styles/**&#47;*.json} → {@code config:sub/name} — where the in-game
 *       style editor saves, and where a hand-written style can go without building a pack.</li>
 * </ol>
 * Loader glue registers it as a client resource reload listener; the config folder is rescanned on every
 * reload and on {@link #reloadLocal}.
 * <p>
 * Styles only exist on the client. A {@code config:} style is therefore personal: on a server, other
 * players see the default unless they have the same file (or it ships in a resource pack).
 */
public final class DialogStyles extends SimpleJsonResourceReloadListener {
    public static final String FOLDER = "npc_styles";
    public static final String LOCAL_NAMESPACE = "config";
    private static final DialogStyles INSTANCE = new DialogStyles();

    private Map<ResourceLocation, DialogStyle> packStyles = Map.of();
    private Map<ResourceLocation, DialogStyle> styles = Map.of();

    private DialogStyles() {
        super(new Gson(), FOLDER);
    }

    public static DialogStyles get() {
        return INSTANCE;
    }

    /** {@code config/npcs_ld/styles} on this client. */
    public static Path localDir() {
        return Services.PLATFORM.getConfigDirectory().resolve(NpcsLd.MOD_ID).resolve("styles");
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, DialogStyle> loaded = new LinkedHashMap<>();
        files.forEach((id, json) -> parse(id, json).ifPresent(style -> loaded.put(id, style)));
        packStyles = Collections.unmodifiableMap(loaded);
        rebuild();
        NpcsLd.LOGGER.info("Loaded {} dialog style(s)", styles.size());
    }

    /** Rescan the config folder only (no resource reload). */
    public void reloadLocal() {
        rebuild();
    }

    private void rebuild() {
        Map<ResourceLocation, DialogStyle> all = new LinkedHashMap<>(packStyles);
        for (var entry : net.ledok.npcsld.util.LocalFiles.scanJson(localDir(), true).entrySet()) {
            ResourceLocation id = ResourceLocation.tryBuild(LOCAL_NAMESPACE, entry.getKey().toLowerCase(Locale.ROOT));
            if (id == null) { NpcsLd.LOGGER.warn("Skipping style {}: not a valid id", entry.getValue()); continue; }
            net.ledok.npcsld.util.LocalFiles.readLenient(entry.getValue()).flatMap(json -> parse(id, json)).ifPresent(style -> all.put(id, style));
        }
        styles = Collections.unmodifiableMap(all);
    }

    private static java.util.Optional<DialogStyle> parse(ResourceLocation id, JsonElement json) {
        return DialogStyle.CODEC.parse(JsonOps.INSTANCE, json)
                .resultOrPartial(err -> NpcsLd.LOGGER.error("Bad dialog style {}: {}", id, err));
    }

    /** The name {@link #saveLocal} keeps a style under: different ones can come to the same file. */
    public static String localName(String name) { return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_./-]", "_"); }

    /**
     * Write a style to the config folder and pick it up at once. The file holds the whole resolved style,
     * not a diff against its base, so it also works dropped into a resource pack as-is.
     *
     * @return the id it is now known by.
     */
    public ResourceLocation saveLocal(String name, DialogStyle style) throws IOException {
        String safe = localName(name);
        Path file = net.ledok.npcsld.util.LocalFiles.file(localDir(), safe);
        JsonElement json = DialogStyle.CODEC.encodeStart(JsonOps.INSTANCE, style).getOrThrow();
        net.ledok.npcsld.util.LocalFiles.write(file, DialogManager.GSON.toJson(json));
        reloadLocal();
        return ResourceLocation.fromNamespaceAndPath(LOCAL_NAMESPACE, safe);
    }

    public Map<ResourceLocation, DialogStyle> all() { return styles; }

    /** Requested style → default style → built-in fallback. */
    public DialogStyle resolve(ResourceLocation id) {
        DialogStyle s = id == null ? null : styles.get(id);
        if (s == null && id != null) NpcsLd.LOGGER.warn("Unknown dialog style {}, using default", id);
        if (s == null) s = styles.get(DialogStyle.DEFAULT_ID);
        return s != null ? s : DialogStyle.FALLBACK;
    }
}
