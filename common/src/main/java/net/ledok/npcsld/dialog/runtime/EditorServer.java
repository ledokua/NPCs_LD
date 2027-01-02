package net.ledok.npcsld.dialog.runtime;

import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.GraphValidator;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.EditorPayloads;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/** Server side of the editor: sends graphs to editing clients and writes what they save back. */
public final class EditorServer {
    private EditorServer() {}

    public static void open(ServerPlayer player, ResourceLocation dialogId, @Nullable Entity npc) {
        if (!player.hasPermissions(2)) {
            player.sendSystemMessage(Component.translatable("npcs_ld.editor.no_permission").withStyle(ChatFormatting.RED));
            return;
        }
        DialogGraph graph = DialogManager.get().graph(dialogId);
        String json = graph != null ? DialogManager.toJson(graph) : DialogManager.toJson(DialogGraph.builder().build());
        DialogNetwork.INSTANCE.sendToPlayer(player, new EditorPayloads.Open(dialogId, json, npc != null ? npc.getId() : -1, DialogManager.get().version(dialogId)));
    }

    /** The editing client asked to load another dialog into the editor. */
    public static void requestOpen(ServerPlayer player, EditorPayloads.RequestOpen payload) {
        Entity npc = payload.npcEntityId() >= 0 ? player.serverLevel().getEntity(payload.npcEntityId()) : null;
        open(player, payload.dialogId(), npc);
    }

    /** "Extract text to lang key": write the entry into config/npcs_ld/lang/en_us.json. Replies in chat. */
    public static void extractLang(ServerPlayer player, EditorPayloads.ExtractLang payload) {
        if (!player.hasPermissions(2)) {
            player.sendSystemMessage(Component.translatable("npcs_ld.editor.no_permission").withStyle(ChatFormatting.RED));
            return;
        }
        String key = payload.key();
        if (!key.matches("[A-Za-z0-9_.\\-]{1,200}") || payload.value().isBlank()) {
            player.sendSystemMessage(Component.translatable("npcs_ld.editor.extract_failed", key).withStyle(ChatFormatting.RED));
            return;
        }
        try {
            net.ledok.npcsld.dialog.ServerLang.get().putLocal("en_us", key, payload.value());
            player.sendSystemMessage(Component.translatable("npcs_ld.editor.extracted", key).withStyle(ChatFormatting.GREEN));
        } catch (java.io.IOException | RuntimeException e) { // the file is there, but it is not JSON
            player.sendSystemMessage(Component.translatable("npcs_ld.editor.extract_failed", e.getMessage()).withStyle(ChatFormatting.RED));
        }
    }

    /** UTF-8 worst case per {@link EditorPayloads.LangTable} chunk: far under the 1 MiB custom payload limit. */
    static final int LANG_CHUNK_BYTES = 256 * 1024;

    /** The editing client asked for the server's npc_lang table (its {t:} picker and preview), in its language. */
    public static void sendLang(ServerPlayer player) {
        if (!player.hasPermissions(2)) return;
        for (EditorPayloads.LangTable chunk : langChunks(net.ledok.npcsld.dialog.ServerLang.get().tableFor(player), LANG_CHUNK_BYTES)) {
            DialogNetwork.INSTANCE.sendToPlayer(player, chunk);
        }
    }

    /**
     * The table as payload chunks of at most {@code maxBytes} (UTF-8 worst case), first and last flagged; an empty
     * table is one empty chunk. Entries a payload cannot carry (see {@link EditorPayloads.LangTable}) are skipped.
     */
    static java.util.List<EditorPayloads.LangTable> langChunks(java.util.Map<String, String> table, int maxBytes) {
        java.util.List<EditorPayloads.LangTable> out = new java.util.ArrayList<>();
        java.util.List<String> keys = new java.util.ArrayList<>(), values = new java.util.ArrayList<>();
        int bytes = 0;
        for (var e : table.entrySet()) {
            String key = e.getKey(), value = e.getValue();
            if (key.length() > EditorPayloads.LangTable.MAX_KEY || value.length() > EditorPayloads.LangTable.MAX_VALUE) continue;
            int size = (key.length() + value.length()) * 3 + 10;
            if (!keys.isEmpty() && bytes + size > maxBytes) {
                out.add(new EditorPayloads.LangTable(keys, values, out.isEmpty(), false));
                keys = new java.util.ArrayList<>();
                values = new java.util.ArrayList<>();
                bytes = 0;
            }
            keys.add(key);
            values.add(value);
            bytes += size;
        }
        out.add(new EditorPayloads.LangTable(keys, values, out.isEmpty(), true));
        return out;
    }

    /** The editing client asked for every dialog id (the Load… list). Writable ids sort first. */
    public static void sendDialogList(ServerPlayer player) {
        if (!player.hasPermissions(2)) return;
        var ids = DialogManager.get().graphs().keySet().stream().map(ResourceLocation::toString)
                .sorted(java.util.Comparator.comparing((String s) ->
                        !(s.startsWith(DialogManager.WORLD_NAMESPACE + ":") || s.startsWith(DialogManager.CONFIG_NAMESPACE + ":")))
                        .thenComparing(s -> s))
                .toList();
        DialogNetwork.INSTANCE.sendToPlayer(player, new EditorPayloads.DialogList(ids));
    }

    /**
     * Save a one-file NPC preset into the world's preset folder: the NPC's appearance, the graph the editor
     * currently shows (under its dialog id), and every dialog reached through open_dialog actions.
     */
    public static void saveNpcPreset(ServerPlayer player, EditorPayloads.SaveNpcPreset payload) {
        ResourceLocation dialogId = payload.dialogId();
        if (!player.hasPermissions(2)) { reply(player, dialogId, false, "operator level 2 required"); return; }
        if (!(player.serverLevel().getEntity(payload.npcEntityId()) instanceof NpcEntity npc)) {
            reply(player, dialogId, false, "no NPC attached to this editor"); return;
        }
        DialogGraph graph;
        try {
            graph = DialogManager.fromJson(payload.graphJson());
        } catch (Exception e) {
            reply(player, dialogId, false, "invalid graph: " + e.getMessage());
            return;
        }
        String blocked = errorSummary(graph);
        if (blocked != null) { reply(player, dialogId, false, "not saved: " + blocked); return; }
        java.util.Map<ResourceLocation, DialogGraph> dialogs = new java.util.LinkedHashMap<>();
        dialogs.put(dialogId, graph);
        for (ResourceLocation ref : net.ledok.npcsld.npc.NpcPresets.referencedDialogs(graph)) {
            net.ledok.npcsld.npc.NpcPresets.collectDialogs(ref, dialogs);
        }
        net.ledok.npcsld.npc.NpcData data = npc.data().withDialog(java.util.Optional.of(dialogId));
        var preset = new net.ledok.npcsld.npc.NpcPreset(data, dialogs, java.util.Optional.empty());
        try {
            var file = net.ledok.npcsld.npc.NpcPresets.save(
                    net.ledok.npcsld.npc.NpcPresets.worldDir(player.serverLevel().getServer()), payload.presetName(), preset);
            reply(player, dialogId, true, "preset '" + file.getFileName() + "' saved (appearance + "
                    + dialogs.size() + " dialog(s)) — spawn it with /npcs_ld npc spawn preset");
        } catch (Exception e) {
            reply(player, dialogId, false, "preset save failed: " + e.getMessage());
        }
    }

    /** Copy a stack from the sender's inventory into an NPC equipment slot (invIndex -1 clears). */
    public static void setNpcSlot(ServerPlayer player, EditorPayloads.SetNpcSlot payload) {
        if (!player.hasPermissions(2)) return;
        if (!(player.serverLevel().getEntity(payload.npcEntityId()) instanceof NpcEntity npc)) return;
        var slots = net.minecraft.world.entity.EquipmentSlot.values();
        if (payload.slot() < 0 || payload.slot() >= slots.length) return;
        var slot = slots[payload.slot()];
        var stack = payload.invIndex() >= 0 && payload.invIndex() < player.getInventory().getContainerSize()
                ? player.getInventory().getItem(payload.invIndex()).copy()
                : net.minecraft.world.item.ItemStack.EMPTY;
        npc.setItemSlot(slot, stack);
        npc.setDropChance(slot, 0);
    }

    /** Apply NPC data edited in the client's NPC editor. */
    public static void updateNpc(ServerPlayer player, EditorPayloads.UpdateNpc payload) {
        if (!player.hasPermissions(2)) return;
        if (!(player.serverLevel().getEntity(payload.npcEntityId()) instanceof NpcEntity npc)) return;
        try {
            com.google.gson.JsonElement json = DialogManager.GSON.fromJson(payload.npcDataJson(), com.google.gson.JsonElement.class);
            net.ledok.npcsld.npc.NpcData data = net.ledok.npcsld.npc.NpcData.CODEC
                    .parse(DialogManager.ops(), json).getOrThrow();
            npc.setData(data);
        } catch (Exception e) {
            player.sendSystemMessage(Component.literal("[NPCs_LD] Bad NPC data: " + e.getMessage()).withStyle(ChatFormatting.RED));
        }
    }

    /** Only these namespaces map to writable folders. */
    public static boolean isWritable(ResourceLocation id) {
        return DialogManager.WORLD_NAMESPACE.equals(id.getNamespace()) || DialogManager.CONFIG_NAMESPACE.equals(id.getNamespace());
    }

    public static void save(ServerPlayer player, EditorPayloads.Save payload) {
        ResourceLocation id = payload.dialogId();
        if (!player.hasPermissions(2)) { reply(player, id, false, "operator level 2 required"); return; }
        if (!isWritable(id)) { reply(player, id, false, "only world: and config: dialogs can be saved (use Save as)"); return; }
        DialogGraph graph;
        try {
            graph = DialogManager.fromJson(payload.graphJson());
        } catch (Exception e) {
            reply(player, id, false, "invalid graph: " + e.getMessage());
            return;
        }
        int now = DialogManager.get().version(id);
        if (payload.version() != now) {
            DialogNetwork.INSTANCE.sendToPlayer(player, new EditorPayloads.SaveResult(id, false, "not saved: " + id + " is not what it was when you opened it", now, true));
            return;
        }
        String blocked = errorSummary(graph);
        if (blocked != null) { reply(player, id, false, "not saved: " + blocked); return; }
        String extra = DialogManager.get().isDamaged(id) ? " · the file could not be read completely before, a copy of it is kept beside it" : "";
        try {
            DialogManager.get().saveLocal(id, graph);
        } catch (java.io.IOException | RuntimeException e) {
            reply(player, id, false, "write failed: " + e.getMessage());
            return;
        }
        // Re-point the NPC that opened the editor if the graph was saved under a new id.
        Entity npc = payload.npcEntityId() >= 0 ? player.serverLevel().getEntity(payload.npcEntityId()) : null;
        if (npc instanceof NpcEntity n && !n.data().dialog().map(id::equals).orElse(false)) {
            n.update(d -> d.withDialog(java.util.Optional.of(id)));
            extra += " · NPC now uses it";
        }
        reply(player, id, true, "saved " + id + " (" + graph.nodes().size() + " nodes)" + extra);
    }

    /**
     * Validator errors block saving (warnings do not): the first error and a count, or null when the graph
     * has none. Loading stays permissive so a broken file can still be opened and fixed in the editor.
     */
    static @Nullable String errorSummary(DialogGraph graph) {
        var errors = GraphValidator.validate(graph).stream().filter(p -> p.severity() == GraphValidator.Severity.ERROR).toList();
        if (errors.isEmpty()) return null;
        return errors.size() + " error(s), first: " + errors.get(0) + " — see Problems";
    }

    private static void reply(ServerPlayer player, ResourceLocation id, boolean ok, String msg) {
        // Versions are for those who can save; anybody can send the packet that gets this answer.
        int version = player.hasPermissions(2) ? DialogManager.get().version(id) : 0;
        DialogNetwork.INSTANCE.sendToPlayer(player, new EditorPayloads.SaveResult(id, ok, msg, version, false));
    }
}
