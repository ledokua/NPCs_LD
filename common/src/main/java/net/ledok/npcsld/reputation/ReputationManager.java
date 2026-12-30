package net.ledok.npcsld.reputation;

import com.google.gson.JsonElement;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.util.LocalFiles;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Loads reputations the way {@link DialogManager} loads dialogs, later sources overriding earlier ones:
 * <ol>
 *   <li>datapacks / mod jars: {@code data/<ns>/npc_reputations/*.json} → {@code <ns>:name}</li>
 *   <li>server config: {@code config/npcs_ld/reputations/** /*.json} → {@code config:sub/name}</li>
 *   <li>this world: {@code world/data/npcs_ld/reputations/** /*.json} → {@code world:sub/name}</li>
 * </ol>
 */
public final class ReputationManager extends SimpleJsonResourceReloadListener {
    public static final String FOLDER = "npc_reputations";
    private static final ReputationManager INSTANCE = new ReputationManager();

    private Map<ResourceLocation, Reputation> datapack = Map.of();
    private Map<ResourceLocation, Reputation> all = Map.of();
    private @Nullable Path configDir;
    private @Nullable Path worldDir;

    private ReputationManager() {
        super(DialogManager.GSON, FOLDER);
    }

    public static ReputationManager get() { return INSTANCE; }

    /** Set (or clear with nulls) the local folders; the same two roots the dialogs use. */
    public void setLocalPaths(@Nullable Path configDir, @Nullable Path worldDataDir) {
        this.configDir = configDir == null ? null : configDir.resolve(NpcsLd.MOD_ID).resolve("reputations");
        this.worldDir = worldDataDir == null ? null : worldDataDir.resolve("reputations");
    }

    public Map<ResourceLocation, Reputation> all() { return all; }
    public @Nullable Reputation reputation(ResourceLocation id) { return all.get(id); }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, Reputation> loaded = new LinkedHashMap<>();
        files.forEach((id, json) -> parseInto(loaded, id, json));
        datapack = Collections.unmodifiableMap(loaded);
        reloadLocal();
    }

    /** Rescan the config and world folders (no datapack reload). */
    public void reloadLocal() {
        Map<ResourceLocation, Reputation> next = new LinkedHashMap<>(datapack);
        scan(configDir, DialogManager.CONFIG_NAMESPACE, next);
        scan(worldDir, DialogManager.WORLD_NAMESPACE, next);
        all = Collections.unmodifiableMap(next);
        next.forEach((id, r) -> r.problems(id, next.keySet()).forEach(p -> NpcsLd.LOGGER.warn("Reputation {}: {}", id, p)));
        if (!next.isEmpty()) NpcsLd.LOGGER.info("Loaded {} reputation(s)", next.size());
        Reputations.definitionsChanged();
    }

    private static void scan(@Nullable Path dir, String namespace, Map<ResourceLocation, Reputation> into) {
        LocalFiles.scanJson(dir, true).forEach((name, file) -> {
            ResourceLocation id = ResourceLocation.tryBuild(namespace, name.toLowerCase(Locale.ROOT));
            if (id == null) NpcsLd.LOGGER.warn("Skipping reputation file with invalid name: {}", file);
            else LocalFiles.readLenient(file).ifPresent(json -> parseInto(into, id, json));
        });
    }

    private static void parseInto(Map<ResourceLocation, Reputation> into, ResourceLocation id, JsonElement json) {
        Reputation.CODEC.parse(DialogManager.ops(), json)
                .resultOrPartial(err -> NpcsLd.LOGGER.error("Failed to parse reputation {}: {}", id, err))
                .ifPresent(r -> into.put(id, r));
    }

    /** Write one to the world (or config) folder and take it into use at once. */
    public void saveLocal(ResourceLocation id, Reputation reputation) throws IOException {
        Path file = file(id);
        Files.createDirectories(file.getParent());
        Files.writeString(file, DialogManager.GSON.toJson(Reputation.CODEC.encodeStart(DialogManager.ops(), reputation).getOrThrow()),
                StandardCharsets.UTF_8);
        reloadLocal();
    }

    /** Remove a local file. What players have earned stays in the save, so putting the file back brings it back. */
    public boolean deleteLocal(ResourceLocation id) throws IOException {
        boolean deleted = Files.deleteIfExists(file(id));
        if (deleted) reloadLocal();
        return deleted;
    }

    private Path file(ResourceLocation id) throws IOException {
        Path dir = switch (id.getNamespace()) {
            case DialogManager.WORLD_NAMESPACE -> worldDir;
            case DialogManager.CONFIG_NAMESPACE -> configDir;
            default -> null;
        };
        if (dir == null) throw new IOException("No local folder for namespace '" + id.getNamespace() + "' (use world: or config:)");
        return dir.resolve(id.getPath() + ".json");
    }

    /** Everything that is wrong with one, for the commands and the editor. */
    public List<String> problems(ResourceLocation id) {
        Reputation r = all.get(id);
        return r == null ? List.of() : r.problems(id, all.keySet());
    }
}
