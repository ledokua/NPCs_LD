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
 * Loader glue registers the instance as a server-data reload listener, calls {@link #setLocalPaths} on
 * server start and {@link #onTagsLoaded} whenever the server has bound item tags.
 */
public final class DialogManager extends SimpleJsonResourceReloadListener {
    public static final String FOLDER = "npc_dialogs";
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static final DialogManager INSTANCE = new DialogManager();

    public static final String CONFIG_NAMESPACE = "config";
    public static final String WORLD_NAMESPACE = "world";

    private Map<ResourceLocation, DialogGraph> datapackGraphs = Map.of();
    private Map<ResourceLocation, DialogGraph> graphs = Map.of();
    /** The datapack graphs' own problems: every rebuild lays the local files' results over a copy of these. */
    private Map<ResourceLocation, List<GraphValidator.Problem>> datapackProblems = new LinkedHashMap<>();
    private Map<ResourceLocation, List<GraphValidator.Problem>> problems = new LinkedHashMap<>();
    /** Dialogs with parts that could not be read: what is loaded of them is not all there is in the file. */
    private final java.util.Set<ResourceLocation> damaged = new java.util.HashSet<>();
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
        // Item tags load with this same datapack reload but are bound only after every reload listener has run, so
        // the registry holds no tags yet (startup) or the previous reload's (/reload): {item:#tag} is not judged
        // and nothing is logged here. onTagsLoaded checks everything again once the tags are in.
        Map<ResourceLocation, DialogGraph> loaded = new LinkedHashMap<>();
        Map<ResourceLocation, List<GraphValidator.Problem>> found = new LinkedHashMap<>();
        damaged.removeIf(id -> !isLocal(id));
        // Vanilla leaves out, and logs, what is no JSON at all.
        var names = net.minecraft.resources.FileToIdConverter.json(FOLDER);
        names.listMatchingResources(manager).keySet().forEach(file -> { if (!files.containsKey(names.fileToId(file))) damaged.add(names.fileToId(file)); });
        files.forEach((id, json) -> parseInto(loaded, found, id, json, false));
        datapackGraphs = Collections.unmodifiableMap(loaded);
        datapackProblems = found;
        rebuild(false);
    }

    /**
     * Loader glue: the server has bound item tags — at startup and after every successful {@code /reload}, once the
     * reload listeners are done. Checks every graph again with the tags, and logs what it finds.
     */
    public void onTagsLoaded() {
        Map<ResourceLocation, List<GraphValidator.Problem>> found = new LinkedHashMap<>();
        datapackGraphs.forEach((id, graph) -> keepProblems(found, id, GraphValidator.validate(graph, 4, true), false));
        datapackProblems = found;
        Map<ResourceLocation, List<GraphValidator.Problem>> all = new LinkedHashMap<>(found);
        graphs.forEach((id, graph) -> {
            if (datapackGraphs.get(id) != graph) keepProblems(all, id, GraphValidator.validate(graph, 4, true), false);
        });
        problems = all;
        problems.forEach(DialogManager::log);
        net.ledok.npcsld.quest.QuestIndex.get().problems().forEach(p -> NpcsLd.LOGGER.warn("Quest {}", p));
        NpcsLd.LOGGER.info("Checked {} dialog graph(s) with item tags loaded, {} with problems", graphs.size(), problems.size());
    }

    /**
     * Rescan the config and world folders (no datapack reload). Outside a reload the bound tags are the ones the
     * server runs with, so local files are judged against them right away.
     */
    public void reloadLocal() {
        rebuild(true);
    }

    private void rebuild(boolean checkTags) {
        Map<ResourceLocation, DialogGraph> all = new LinkedHashMap<>(datapackGraphs);
        // A local file's results replace a datapack dialog's only while that file still parses: once an override is
        // deleted or broken, the datapack dialog is back, and so are its own problems.
        problems = new LinkedHashMap<>(datapackProblems);
        damaged.removeIf(DialogManager::isLocal);
        int local = 0;
        local += scanFolder(configDialogsDir, CONFIG_NAMESPACE, all, checkTags);
        local += scanFolder(worldDialogsDir, WORLD_NAMESPACE, all, checkTags);
        graphs = Collections.unmodifiableMap(all);
        net.ledok.npcsld.quest.QuestIndex.rebuild(graphs);
        if (checkTags) net.ledok.npcsld.quest.QuestIndex.get().problems().forEach(p -> NpcsLd.LOGGER.warn("Quest {}", p));
        if (checkTags) {
            NpcsLd.LOGGER.info("Loaded {} dialog graph(s) ({} from datapacks, {} local), {} with problems",
                    graphs.size(), datapackGraphs.size(), local, problems.size());
        } else {
            NpcsLd.LOGGER.info("Loaded {} dialog graph(s) ({} from datapacks, {} local); checking them once item tags are loaded",
                    graphs.size(), datapackGraphs.size(), local);
        }
    }

    private static boolean isLocal(ResourceLocation id) { return id.getNamespace().equals(CONFIG_NAMESPACE) || id.getNamespace().equals(WORLD_NAMESPACE); }

    private int scanFolder(@Nullable Path dir, String namespace, Map<ResourceLocation, DialogGraph> into, boolean checkTags) {
        int count = 0;
        for (var entry : net.ledok.npcsld.util.LocalFiles.scanJson(dir, true).entrySet()) {
            Path file = entry.getValue();
            ResourceLocation id = ResourceLocation.tryBuild(namespace, entry.getKey().toLowerCase(Locale.ROOT));
            if (id == null) {
                NpcsLd.LOGGER.warn("Skipping dialog file with invalid name: {}", file);
                continue;
            }
            Optional<JsonElement> json = net.ledok.npcsld.util.LocalFiles.readLenient(file);
            if (json.isEmpty()) damaged.add(id);
            else if (parseInto(into, problems, id, json.get(), checkTags)) count++;
        }
        return count;
    }

    /** Parse one file; results checked without tags are not logged, since onTagsLoaded checks them again. */
    private boolean parseInto(Map<ResourceLocation, DialogGraph> into, Map<ResourceLocation, List<GraphValidator.Problem>> problemsInto,
                              ResourceLocation id, JsonElement json, boolean checkTags) {
        damaged.remove(id);
        Optional<DialogGraph> graph = DialogGraph.CODEC.parse(ops(), json).resultOrPartial(err -> {
            NpcsLd.LOGGER.error("Failed to parse dialog {}: {}", id, err);
            damaged.add(id);
        });
        if (graph.isEmpty()) return false;
        keepProblems(problemsInto, id, GraphValidator.validate(graph.get(), 4, checkTags), checkTags);
        into.put(id, graph.get());
        return true;
    }

    private static void keepProblems(Map<ResourceLocation, List<GraphValidator.Problem>> into, ResourceLocation id,
                                     List<GraphValidator.Problem> p, boolean log) {
        into.remove(id);
        if (p.isEmpty()) return;
        into.put(id, p);
        if (log) log(id, p);
    }

    private static void log(ResourceLocation id, List<GraphValidator.Problem> p) {
        for (GraphValidator.Problem problem : p) {
            if (problem.severity() == GraphValidator.Severity.ERROR) NpcsLd.LOGGER.error("Dialog {}: {}", id, problem);
            else NpcsLd.LOGGER.warn("Dialog {}: {}", id, problem);
        }
    }

    /**
     * Write a graph to the world (or config) folder as pretty JSON and register it immediately. A file that could not be read,
     * or not completely, holds more than what is being written: a copy of it is kept.
     */
    public void saveLocal(ResourceLocation id, DialogGraph graph) throws IOException {
        Path file = localFile(id);
        String json = toJson(graph);
        if (isDamaged(id)) net.ledok.npcsld.util.LocalFiles.keepCopy(file, "broken");
        net.ledok.npcsld.util.LocalFiles.write(file, json);
        reloadLocal();
    }

    /** The same, but a dialog that is there already and says something else is kept as a copy. True when that was so. */
    public boolean saveLocalKeeping(ResourceLocation id, DialogGraph graph) throws IOException {
        int there = version(id);
        if (there != 0 && there == versionOf(graph)) return false; // just what is there
        boolean other = there != 0 && !isDamaged(id);
        if (other) net.ledok.npcsld.util.LocalFiles.keepCopy(localFile(id), "replaced");
        saveLocal(id, graph);
        return other;
    }

    private Path localFile(ResourceLocation id) throws IOException {
        Path dir = switch (id.getNamespace()) {
            case WORLD_NAMESPACE -> worldDialogsDir;
            case CONFIG_NAMESPACE -> configDialogsDir;
            default -> null;
        };
        if (dir == null) throw new IOException("No local folder for namespace '" + id.getNamespace() + "' (use world: or config:)");
        return net.ledok.npcsld.util.LocalFiles.file(dir, id.getPath());
    }

    /** Whether the file holds more than could be read, so that writing back what was read would lose it. */
    public boolean isDamaged(ResourceLocation id) { return damaged.contains(id); }

    /** Whether a dialog is here and was read completely. One that isn't may be back the next time its file is read. */
    public boolean isWhole(ResourceLocation id) { return graph(id) != null && !isDamaged(id); }

    /** Whether any dialog file is broken, so that something may seem to be gone that is only out of reach. */
    public boolean anyDamaged() { return !damaged.isEmpty(); }

    /** What a dialog is like now, to tell later whether it is still the same; 0 for one that doesn't exist. */
    public int version(ResourceLocation id) {
        DialogGraph graph = graphs.get(id);
        if (graph == null) return 0;
        Version known = versions.get(id);
        if (known == null || known.of() != graph) versions.put(id, known = new Version(graph, versionOf(graph)));
        return known.hash();
    }

    private static int versionOf(DialogGraph graph) {
        int hash = DialogGraph.CODEC.encodeStart(ops(), graph).getOrThrow().hashCode();
        return hash == 0 ? 1 : hash;
    }

    /** A big dialog takes a moment to write out, and its version is asked for with every answer to an editor. */
    private record Version(DialogGraph of, int hash) {}

    private final Map<ResourceLocation, Version> versions = new java.util.concurrent.ConcurrentHashMap<>();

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
