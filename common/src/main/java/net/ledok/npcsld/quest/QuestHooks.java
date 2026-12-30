package net.ledok.npcsld.quest;

import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.ledok.npcsld.reputation.ReputationManager;
import net.ledok.npcsld.reputation.Reputations;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Path;

/** The one door between the loaders' events and everything quests and reputation do with them. */
public final class QuestHooks {
    private QuestHooks() {}

    /** Before the worlds are loaded. */
    public static void onServerStarting(MinecraftServer server, Path configDir) {
        QuestSettings.setLocalPath(configDir);
        QuestSettings.reload();
        ReputationManager.get().setLocalPaths(configDir, PlayerFlagsData.worldDataDir(server));
        QuestTemplates.get().setLocalPath(configDir);
    }

    public static void onServerStarted(MinecraftServer server) {
        Reputations.onServerStarted(server);
        reloadLocal();
    }

    /** Read the config and world folders again, for {@code /npcs_ld dialogs reload} too. */
    public static void reloadLocal() {
        QuestSettings.reload();
        ReputationManager.get().reloadLocal();
        QuestTemplates.get().reloadLocal();
    }

    /** Other settings from the editor or a command: written down, in force at once, and everybody's screen told. */
    public static void settingsChanged(MinecraftServer server, QuestSettings next) throws java.io.IOException {
        QuestSettings.save(next);
        Reputations.definitionsChanged();
        QuestEngine.refreshAll(server);
    }

    /** After everybody has left and all is saved. */
    public static void onServerStopped() {
        Reputations.onServerStopped();
        QuestJournal.onServerStopped();
        ReputationManager.get().setLocalPaths(null, null);
        QuestSettings.setLocalPath(null);
        QuestTemplates.get().setLocalPath(null);
    }

    public static void onJoin(ServerPlayer player) {
        if (!ReputationManager.get().all().isEmpty()) Reputations.sendAll(player);
        QuestEngine.onJoin(player);
        if (player.hasPermissions(2)) QuestSettings.problem().ifPresent(p -> player.sendSystemMessage(Component.literal("[NPCs_LD] " + p).withStyle(ChatFormatting.YELLOW)));
    }

    public static void onDisconnect(ServerPlayer player) {
        QuestEngine.onDisconnect(player);
        QuestJournal.onDisconnect(player);
    }
}
