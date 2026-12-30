package net.ledok.npcsld.api;

import net.ledok.npcsld.quest.QuestEngine;
import net.ledok.npcsld.quest.QuestIndex;
import net.ledok.npcsld.reputation.Reputations;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Quests and reputation for other mods, in one place. A quest is named by the id its nodes carry; one that doesn't exist
 * is simply never available, active or completed. Server thread only. {@link QuestEvents} and {@link ReputationEvents} tell
 * of changes.
 */
public final class Quests {
    private Quests() {}

    public static Set<String> all() { return Set.copyOf(QuestIndex.get().quests().keySet()); }

    public static boolean isAvailable(ServerPlayer player, String quest) {
        QuestIndex.Quest q = QuestIndex.get().quest(quest);
        return q != null && QuestEngine.available(player, q);
    }

    public static boolean isActive(ServerPlayer player, String quest) { return QuestEngine.active(player, quest); }
    public static boolean isCompleted(ServerPlayer player, String quest) { return QuestEngine.completed(player, quest); }
    public static boolean isFailed(ServerPlayer player, String quest) { return QuestEngine.failed(player, quest); }

    /** The step the player is in; 0 when the quest is not under way. */
    public static int step(ServerPlayer player, String quest) { return QuestEngine.step(player, quest); }

    /** The ending it was completed with. */
    public static Optional<String> outcome(ServerPlayer player, String quest) { return QuestEngine.outcome(player, quest); }

    /** Give the quest, if the player may have it. @param giver the NPC it is from, for the journal; null finds one */
    public static boolean take(ServerPlayer player, String quest, @Nullable UUID giver) { return QuestEngine.take(player, quest, giver); }

    public static boolean fail(ServerPlayer player, String quest) { return QuestEngine.fail(player, quest); }

    /**
     * Something happened that an {@code event} objective may be waiting for. This is how a mod's own doings become quest
     * objectives: agree on a name with whoever writes the quests and call this whenever it happens.
     */
    public static void event(ServerPlayer player, String event, int times) { QuestEngine.event(player, event, times); }

    public static int reputation(ServerPlayer player, ResourceLocation reputation) { return Reputations.points(player, reputation); }

    /** Friends and rivals hear of it, as when a dialog does this. */
    public static void addReputation(ServerPlayer player, ResourceLocation reputation, int amount) {
        Reputations.add(player, reputation, amount, true);
    }
}
