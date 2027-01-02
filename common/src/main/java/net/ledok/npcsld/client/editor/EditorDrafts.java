package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Unsaved work of dialog editors that were taken away: the player died, a dialog line came up, the connection was lost.
 * One per dialog of each server, offered when that dialog is opened again. In memory only, for as long as the game runs.
 */
final class EditorDrafts {
    private EditorDrafts() {}

    /**
     * @param json         the same as {@code graph}, or null if a value in it can't be written
     * @param savedId      the dialog the work began from, with {@code savedVersion}: somebody else may have saved it since
     */
    record Draft(DialogGraph graph, @Nullable String json, @Nullable ResourceLocation savedId, int savedVersion) {
        static Draft of(DialogGraph graph, @Nullable ResourceLocation savedId, int savedVersion) {
            String json;
            try {
                json = DialogManager.toJson(graph);
            } catch (RuntimeException e) {
                json = null;
            }
            return new Draft(graph, json, savedId, savedVersion);
        }

        /** Read anew: an enchantment in an item's data belongs to the connection it came from and can't be saved in another. */
        DialogGraph read() {
            if (json == null) return graph;
            try {
                return DialogManager.fromJson(json);
            } catch (RuntimeException e) {
                return graph;
            }
        }
    }

    private record Key(String server, ResourceLocation dialog) {}

    private static final Map<Key, Draft> DRAFTS = new HashMap<>();

    static void keep(String server, ResourceLocation dialog, Draft draft) { DRAFTS.put(new Key(server, dialog), draft); }

    static @Nullable Draft get(String server, ResourceLocation dialog) { return DRAFTS.get(new Key(server, dialog)); }

    /** Only this one: another that took its place stays. */
    static void drop(Draft draft) { DRAFTS.values().removeIf(d -> d == draft); }

    /** Which server the player is on: dialogs of two servers often have the same ids. */
    static String server() {
        Minecraft mc = Minecraft.getInstance();
        var own = mc.getSingleplayerServer();
        if (own != null) return "world " + own.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        var server = mc.getCurrentServer();
        var connection = mc.getConnection();
        // The address too: a server can hand the player over to another under the same entry of the list.
        return "server " + (server == null ? "" : server.ip) + " " + (connection == null ? "" : connection.getConnection().getRemoteAddress());
    }
}
