package net.ledok.npcsld.npc;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.ledok.vectorlib.platform.Services;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Presets come from three places, later ones shadowing earlier:
 * <ol>
 *   <li>datapacks / mod jars: {@code data/<ns>/npc_presets/**&#47;*.json} → {@code <ns>:sub/name}
 *       (see {@link NpcPresetManager})</li>
 *   <li>this instance: {@code config/npcs_ld/presets/**&#47;*.json} → {@code sub/name}</li>
 *   <li>this world: {@code <world>/data/npcs_ld/presets/**&#47;*.json} → {@code sub/name}</li>
 * </ol>
 * Local names are the path under the folder without {@code .json}, so subfolders group them; datapack ones
 * are addressed by their full id, which is why the two can never collide.
 */
public final class NpcPresets {
    private NpcPresets() {}

    public static Path configDir() {
        return Services.PLATFORM.getConfigDirectory().resolve(NpcsLd.MOD_ID).resolve("presets");
    }

    public static Path worldDir(MinecraftServer server) {
        return PlayerFlagsData.worldDataDir(server).resolve("presets");
    }

    /** Every name that can be spawned: datapack ids first, then local files. */
    public static List<String> names(MinecraftServer server) {
        List<String> out = new ArrayList<>();
        NpcPresetManager.get().all().keySet().stream().map(ResourceLocation::toString).sorted().forEach(out::add);
        out.addAll(list(server).keySet());
        return out;
    }

    /** Resolve a name from any source. A local file wins; otherwise it is read as a datapack id. */
    public static Optional<NpcPreset> find(MinecraftServer server, String name) {
        Path file = list(server).get(name);
        if (file != null) return load(file);
        ResourceLocation id = ResourceLocation.tryParse(name);
        return id == null ? Optional.empty() : Optional.ofNullable(NpcPresetManager.get().all().get(id));
    }

    /**
     * The command takes preset names as a resource-location argument (it allows {@code /} and {@code :}, unlike
     * a bare string). Local names have no namespace, so {@code quests/mayor} arrives as {@code minecraft:quests/mayor}
     * and is looked up by path; anything else is a datapack id.
     */
    public static String commandName(ResourceLocation id) {
        return ResourceLocation.DEFAULT_NAMESPACE.equals(id.getNamespace()) ? id.getPath() : id.toString();
    }

    /** name → file, world entries overriding config ones. */
    public static Map<String, Path> list(MinecraftServer server) {
        Map<String, Path> out = new LinkedHashMap<>();
        scan(configDir(), out);
        scan(worldDir(server), out);
        return out;
    }

    /** Recursive, so {@code presets/quests/mayor.json} is simply the preset {@code quests/mayor}. */
    private static void scan(Path dir, Map<String, Path> into) {
        into.putAll(net.ledok.npcsld.util.LocalFiles.scanJson(dir, true));
    }

    public static Optional<NpcPreset> load(Path file) {
        return net.ledok.npcsld.util.LocalFiles.readLenient(file).flatMap(json -> NpcPreset.CODEC.parse(DialogManager.ops(), json)
                .resultOrPartial(err -> NpcsLd.LOGGER.error("Bad preset {}: {}", file, err)));
    }

    /**
     * Write a preset. Re-exporting over an existing file keeps that file's {@code comment} when the new preset
     * has none — in-game writers never author one, and hand-written notes should survive a re-export.
     */
    public static Path save(Path dir, String name, NpcPreset preset) throws IOException {
        String safe = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_./-]", "_");
        Path file = net.ledok.npcsld.util.LocalFiles.file(dir, safe);
        if (preset.comment().isEmpty() && Files.isRegularFile(file)) {
            Optional<String> kept = load(file).flatMap(NpcPreset::comment);
            if (kept.isPresent()) preset = new NpcPreset(preset.npc(), preset.dialogs(), kept);
        }
        JsonElement json = NpcPreset.CODEC.encodeStart(DialogManager.ops(), preset).getOrThrow();
        net.ledok.npcsld.util.LocalFiles.write(file, DialogManager.GSON.toJson(json));
        return file;
    }

    /** Build a preset from a live NPC, inlining its dialog and everything reached through open_dialog actions. */
    public static NpcPreset export(NpcEntity npc) {
        NpcData data = npc.data();
        Map<ResourceLocation, DialogGraph> dialogs = new LinkedHashMap<>();
        data.dialog().ifPresent(id -> collectDialogs(id, dialogs));
        return new NpcPreset(data, dialogs, Optional.empty());
    }

    /** Add the loaded graph for {@code id} and, transitively, every dialog it opens. */
    public static void collectDialogs(ResourceLocation id, Map<ResourceLocation, DialogGraph> out) {
        if (out.containsKey(id)) return;
        DialogGraph g = DialogManager.get().graph(id);
        if (g == null) return;
        out.put(id, g);
        for (ResourceLocation ref : referencedDialogs(g)) collectDialogs(ref, out);
    }

    /** Dialog ids referenced by open_dialog actions anywhere in the graph (groups included). */
    public static java.util.Set<ResourceLocation> referencedDialogs(DialogGraph g) {
        java.util.Set<ResourceLocation> out = new java.util.LinkedHashSet<>();
        for (var node : g.nodes().values()) {
            if (node instanceof net.ledok.npcsld.dialog.node.ActionNode a) {
                for (var action : a.actions()) {
                    if (action instanceof net.ledok.npcsld.dialog.action.OpenDialogAction o) out.add(o.dialog());
                }
            } else if (node instanceof net.ledok.npcsld.dialog.node.GroupNode grp) {
                out.addAll(referencedDialogs(grp.graph()));
            }
        }
        return out;
    }

    /**
     * Resolve a preset for spawning: every bundled dialog is written to the local folders under its own id
     * (datapack-namespace ids are redirected into {@code world:}) and the returned data points at the right one.
     * {@code open_dialog} actions inside the bundled graphs follow the same redirects, so a chain spawned from a
     * datapack keeps working after that datapack is removed. A dialog of that id that says something else, newer than the
     * preset perhaps, is kept as a copy beside it.
     *
     * @param replaced told of every dialog that happened to
     */
    public static NpcData resolveForSpawn(String name, NpcPreset preset, java.util.function.Consumer<ResourceLocation> replaced) throws IOException {
        Map<ResourceLocation, ResourceLocation> redirects = new LinkedHashMap<>();
        for (ResourceLocation id : preset.dialogs().keySet()) {
            boolean writable = DialogManager.WORLD_NAMESPACE.equals(id.getNamespace())
                    || DialogManager.CONFIG_NAMESPACE.equals(id.getNamespace());
            if (!writable) redirects.put(id, ResourceLocation.fromNamespaceAndPath(DialogManager.WORLD_NAMESPACE, id.getPath()));
        }
        NpcData data = preset.npc();
        if (data.dialog().map(redirects::containsKey).orElse(false)) data = data.withDialog(Optional.of(redirects.get(data.dialog().get())));
        for (var e : preset.dialogs().entrySet()) {
            ResourceLocation id = redirects.getOrDefault(e.getKey(), e.getKey());
            if (DialogManager.get().saveLocalKeeping(id, redirectDialogs(e.getValue(), redirects))) replaced.accept(id);
        }
        return data;
    }

    public static NpcData resolveForSpawn(String name, NpcPreset preset) throws IOException { return resolveForSpawn(name, preset, id -> {}); }

    /** Copy of {@code g} with every {@code open_dialog} target in {@code redirects} rewritten (groups included). */
    public static DialogGraph redirectDialogs(DialogGraph g, Map<ResourceLocation, ResourceLocation> redirects) {
        if (redirects.isEmpty()) return g;
        boolean any = false;
        List<net.ledok.npcsld.dialog.node.GraphNode> nodes = new ArrayList<>();
        for (var node : g.nodes().values()) {
            net.ledok.npcsld.dialog.node.GraphNode replacement = node;
            if (node instanceof net.ledok.npcsld.dialog.node.ActionNode a) {
                boolean changed = false;
                List<net.ledok.npcsld.dialog.node.ActionNode.Entry> entries = new ArrayList<>();
                for (var entry : a.entries()) {
                    if (entry.action() instanceof net.ledok.npcsld.dialog.action.OpenDialogAction o && redirects.containsKey(o.dialog())) {
                        entries.add(entry.withAction(new net.ledok.npcsld.dialog.action.OpenDialogAction(redirects.get(o.dialog()))));
                        changed = true;
                    } else {
                        entries.add(entry);
                    }
                }
                if (changed) replacement = new net.ledok.npcsld.dialog.node.ActionNode(a.common(), entries);
            } else if (node instanceof net.ledok.npcsld.dialog.node.GroupNode grp) {
                DialogGraph inner = redirectDialogs(grp.graph(), redirects);
                if (inner != grp.graph()) replacement = grp.withGraph(inner);
            }
            if (replacement != node) any = true;
            nodes.add(replacement);
        }
        return any ? new DialogGraph(g.title(), g.comment(), nodes, g.edges(), g.entries()) : g;
    }
}
