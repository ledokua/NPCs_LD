package net.ledok.npcsld.dialog;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.NpcsLd;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Locale;
import java.util.stream.Stream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Loads dialog graphs from three sources, later ones overriding earlier:
 * <ol>
 *   <li>datapacks / mod jars: {@code data/<ns>/npc_dialogs/*.json} → {@code <ns>:name}</li>
 *   <li>server config: {@code config/npcs_ld/dialogs/** /*.json} → {@code config:sub/name}</li>
 *   <li>this world: {@code world/data/npcs_ld/dialogs/** /*.json} → {@code world:sub/name}</li>
 * </ol>
 * The datapack part runs as a reload listener ({@code /reload}); the two folders are rescanned then and on
 * {@link #reloadLocal}. Local files are parsed leniently (comments, trailing commas, unquoted keys allowed).
 * Loader glue registers the instance as a server-data reload listener and calls {@link #setLocalPaths} on
 * server start.
 */
public final class DialogManager extends SimpleJsonResourceReloadListener {
    public static final String FOLDER = "npc_dialogs";
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static final DialogManager INSTANCE = new DialogManager();

    public static final String CONFIG_NAMESPACE = "config";
    public static final String WORLD_NAMESPACE = "world";

    private Map<ResourceLocation, DialogGraph> datapackGraphs = Map.of();
    private Map<ResourceLocation, DialogGraph> graphs = Map.of();
    private Map<ResourceLocation, List<GraphValidator.Problem>> problems = new LinkedHashMap<>();
    private @Nullable Path configDialogsDir;
    private @Nullable Path worldDialogsDir;

    private DialogManager() {
        super(GSON, FOLDER);
    }

    public static DialogManager get() {
        return INSTANCE;
    }

    // ---------------------------------------------------------------- serialization ops
    // Registry-bound item components (enchantments, potions from datapack registries, …) can only encode
    // with registry-aware ops. The server sets its provider around the world lifecycle; clients register a
    // supplier reading the current level, so the editor works on dedicated servers too.

    private static @Nullable net.minecraft.core.HolderLookup.Provider registries;
    private static @Nullable java.util.function.Supplier<net.minecraft.core.HolderLookup.Provider> clientRegistries;

    public static void registries(@Nullable net.minecraft.core.HolderLookup.Provider provider) { registries = provider; }
    public static void clientRegistries(@Nullable java.util.function.Supplier<net.minecraft.core.HolderLookup.Provider> supplier) { clientRegistries = supplier; }

    /** JSON ops for dialog (de)serialization: registry-aware when a world is available. */
    public static com.mojang.serialization.DynamicOps<JsonElement> ops() {
        net.minecraft.core.HolderLookup.Provider p = registries;
        if (p == null && clientRegistries != null) p = clientRegistries.get();
        return p != null ? net.minecraft.resources.RegistryOps.create(JsonOps.INSTANCE, p) : JsonOps.INSTANCE;
    }

    /** Set (or clear with nulls) the local folders; called by loader glue when a server starts/stops. */
    public void setLocalPaths(@Nullable Path configDir, @Nullable Path worldDataDir) {
        this.configDialogsDir = configDir == null ? null : configDir.resolve(NpcsLd.MOD_ID).resolve("dialogs");
        this.worldDialogsDir = worldDataDir == null ? null : worldDataDir.resolve("dialogs");
    }

    public @Nullable Path worldDialogsDir() { return worldDialogsDir; }
    public @Nullable Path configDialogsDir() { return configDialogsDir; }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, DialogGraph> loaded = new LinkedHashMap<>();
        problems = new LinkedHashMap<>();
        files.forEach((id, json) -> parseInto(loaded, id, json));
        datapackGraphs = Collections.unmodifiableMap(loaded);
        rebuild();
    }

    /** Rescan the config and world folders (no datapack reload). */
    public void reloadLocal() {
        problems.keySet().removeIf(id -> !datapackGraphs.containsKey(id));
        rebuild();
    }

    private void rebuild() {
        Map<ResourceLocation, DialogGraph> all = new LinkedHashMap<>(datapackGraphs);
        int local = 0;
        local += scanFolder(configDialogsDir, CONFIG_NAMESPACE, all);
        local += scanFolder(worldDialogsDir, WORLD_NAMESPACE, all);
        graphs = Collections.unmodifiableMap(all);
        NpcsLd.LOGGER.info("Loaded {} dialog graph(s) ({} from datapacks, {} local), {} with problems",
                graphs.size(), datapackGraphs.size(), local, problems.size());
    }

    private int scanFolder(@Nullable Path dir, String namespace, Map<ResourceLocation, DialogGraph> into) {
        int count = 0;
        for (var entry : net.ledok.npcsld.util.LocalFiles.scanJson(dir, true).entrySet()) {
            Path file = entry.getValue();
            ResourceLocation id = ResourceLocation.tryBuild(namespace, entry.getKey().toLowerCase(Locale.ROOT));
            if (id == null) {
                NpcsLd.LOGGER.warn("Skipping dialog file with invalid name: {}", file);
                continue;
            }
            if (net.ledok.npcsld.util.LocalFiles.readLenient(file).map(json -> parseInto(into, id, json)).orElse(false)) count++;
        }
        return count;
    }


    private boolean parseInto(Map<ResourceLocation, DialogGraph> into, ResourceLocation id, JsonElement json) {
        Optional<DialogGraph> graph = DialogGraph.CODEC.parse(ops(), json).resultOrPartial(err ->
                NpcsLd.LOGGER.error("Failed to parse dialog {}: {}", id, err));
        if (graph.isEmpty()) return false;
        List<GraphValidator.Problem> p = GraphValidator.validate(graph.get());
        problems.remove(id);
        if (!p.isEmpty()) {
            problems.put(id, p);
            for (GraphValidator.Problem problem : p) {
                if (problem.severity() == GraphValidator.Severity.ERROR) NpcsLd.LOGGER.error("Dialog {}: {}", id, problem);
                else NpcsLd.LOGGER.warn("Dialog {}: {}", id, problem);
            }
        }
        into.put(id, graph.get());
        return true;
    }

    /** Write a graph to the world (or config) folder as pretty JSON and register it immediately. */
    public void saveLocal(ResourceLocation id, DialogGraph graph) throws IOException {
        Path dir = switch (id.getNamespace()) {
            case WORLD_NAMESPACE -> worldDialogsDir;
            case CONFIG_NAMESPACE -> configDialogsDir;
            default -> null;
        };
        if (dir == null) throw new IOException("No local folder for namespace '" + id.getNamespace() + "' (use world: or config:)");
        Path file = dir.resolve(id.getPath() + ".json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, toJson(graph), StandardCharsets.UTF_8);
        reloadLocal();
    }

    public @Nullable DialogGraph graph(ResourceLocation id) { return graphs.get(id); }
    public Map<ResourceLocation, DialogGraph> graphs() { return graphs; }
    public List<GraphValidator.Problem> problems(ResourceLocation id) { return problems.getOrDefault(id, List.of()); }

    /** Serialize a graph to pretty JSON (what the editor writes back to the datapack). */
    public static String toJson(DialogGraph graph) {
        JsonElement json = DialogGraph.CODEC.encodeStart(ops(), graph).getOrThrow();
        return GSON.toJson(json);
    }

    public static DialogGraph fromJson(String json) {
        return DialogGraph.CODEC.parse(ops(), GSON.fromJson(json, JsonElement.class)).getOrThrow();
    }
}
