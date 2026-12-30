package net.ledok.npcsld.reputation;

import net.ledok.npcsld.api.ReputationEvents;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.ReputationPayloads;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.npcsld.quest.QuestSettings;
import net.ledok.npcsld.util.Placeholders;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reading and changing what NPCs think of players. Dialogs, commands and other mods all come through here, so limits,
 * ties, events and what the player sees are the same whoever asks. Server thread only.
 */
public final class Reputations {
    private Reputations() {}

    /** The running server, for telling everybody when the files change; null while none runs. */
    private static @Nullable MinecraftServer server;

    public static void onServerStarted(MinecraftServer started) { server = started; }
    public static void onServerStopped() { server = null; }

    /** Whose regard a condition or an action means: the one it names, else the NPC's own. */
    public static Optional<ResourceLocation> resolve(Optional<ResourceLocation> named, DialogContext ctx) {
        return named.or(() -> own(ctx.npc()));
    }

    /** The reputation an NPC belongs to, if any. */
    public static Optional<ResourceLocation> own(@Nullable Entity npc) {
        return npc instanceof NpcEntity n ? n.data().reputation() : Optional.empty();
    }

    /** The player's points; an unknown reputation is nobody's, so 0. */
    public static int points(ServerPlayer player, ResourceLocation id) {
        Reputation r = ReputationManager.get().reputation(id);
        Integer stored = ReputationData.get(player.server).of(player.getUUID()).get(id);
        if (r == null) return stored == null ? 0 : stored;
        return r.clamp(stored == null ? r.start() : stored); // the range may have been narrowed since
    }

    public static Optional<Reputation.Level> level(ServerPlayer player, ResourceLocation id) {
        Reputation r = ReputationManager.get().reputation(id);
        int at = r == null ? -1 : r.levelIndex(points(player, id));
        return at < 0 ? Optional.empty() : Optional.of(r.levels().get(at));
    }

    /**
     * What a change would come to with its ties, before any limits: for telling a player beforehand, and for the change
     * itself. Ties go one step only, so two rivals cannot send a change back and forth.
     */
    public static Map<ResourceLocation, Integer> spread(Map<ResourceLocation, Integer> changes) {
        Map<ResourceLocation, Integer> out = new LinkedHashMap<>(changes);
        if (!QuestSettings.get().reputation()) return Map.of();
        if (!QuestSettings.get().rules().ties()) return out;
        changes.forEach((id, amount) -> {
            Reputation r = ReputationManager.get().reputation(id);
            if (r == null) return;
            for (Reputation.Tie tie : r.ties()) {
                // Somebody this very change already names gets what it says, not that and the tie's share too.
                if (!changes.containsKey(tie.reputation()) && ReputationManager.get().reputation(tie.reputation()) != null) {
                    out.merge(tie.reputation(), tie.of(amount), Integer::sum);
                }
            }
        });
        out.values().removeIf(n -> n == 0);
        return out;
    }

    public static void add(ServerPlayer player, ResourceLocation id, int amount, boolean ties) {
        add(player, Map.of(id, amount), ties);
    }

    /** Several at once are one event to the player: one notice, not one each. */
    public static void add(ServerPlayer player, Map<ResourceLocation, Integer> changes, boolean ties) {
        Map<ResourceLocation, Integer> to = new LinkedHashMap<>();
        (ties ? spread(changes) : changes).forEach((id, amount) -> to.put(id, (int) Math.max(Integer.MIN_VALUE,
                Math.min(Integer.MAX_VALUE, (long) points(player, id) + amount))));
        put(player, to);
    }

    /** Put one at exactly this many points; nobody else hears of it. */
    public static void set(ServerPlayer player, ResourceLocation id, int points) {
        put(player, Map.of(id, points));
    }

    /** Back to a stranger, gone from the journal too. */
    public static void clear(ServerPlayer player, ResourceLocation id) {
        int before = points(player, id);
        if (!ReputationData.get(player.server).clear(player.getUUID(), id)) return;
        sendAll(player);
        int after = points(player, id);
        if (before != after) ReputationEvents.fireChanged(player, id, before, after);
    }

    private static void put(ServerPlayer player, Map<ResourceLocation, Integer> to) {
        if (!QuestSettings.get().reputation()) return;
        boolean announce = QuestSettings.get().shown().notices();
        ReputationData data = ReputationData.get(player.server);
        Map<ResourceLocation, int[]> moved = new LinkedHashMap<>();
        List<ReputationPayloads.Standing> news = new ArrayList<>();
        to.forEach((id, wanted) -> {
            Reputation r = ReputationManager.get().reputation(id);
            int before = points(player, id);
            int after = r == null ? wanted : r.clamp(wanted);
            boolean met = data.of(player.getUUID()).containsKey(id);
            data.put(player.getUUID(), id, after);
            if (before != after) moved.put(id, new int[] { before, after });
            if (r != null && r.show() != Reputation.Show.NEVER && (before != after || !met)) news.add(standing(player, id, r, after, announce ? after - before : 0));
        });
        if (!news.isEmpty()) DialogNetwork.INSTANCE.sendToPlayer(player, new ReputationPayloads.Standings(false, news));
        moved.forEach((id, n) -> ReputationEvents.fireChanged(player, id, n[0], n[1]));
    }

    /** The player speaks to this NPC: from now on they know what it thinks of them. */
    public static void meet(ServerPlayer player, @Nullable Entity npc) {
        ResourceLocation id = own(npc).orElse(null);
        if (id == null || ReputationManager.get().reputation(id) == null) return;
        if (!ReputationData.get(player.server).of(player.getUUID()).containsKey(id)) set(player, id, points(player, id));
    }

    // ---------------------------------------------------------------- what the player's journal knows

    private static ReputationPayloads.Standing standing(ServerPlayer player, ResourceLocation id, Reputation r, int points, int change) {
        return new ReputationPayloads.Standing(id, Placeholders.apply(r.title(), player, null),
                Placeholders.apply(r.description(), player, null), r.iconStack(), points, r.clamp(r.min()), r.clamp(r.max()),
                r.levels(), r.numbers(), change);
    }

    /** Everything the player may see, in place of what the client had: on join, and when the files changed. */
    public static void sendAll(ServerPlayer player) {
        Map<ResourceLocation, Integer> known = ReputationData.get(player.server).of(player.getUUID());
        List<ReputationPayloads.Standing> out = new ArrayList<>();
        if (QuestSettings.get().reputation()) ReputationManager.get().all().forEach((id, r) -> {
            if (r.show() == Reputation.Show.ALWAYS || r.show() == Reputation.Show.KNOWN && known.containsKey(id)) {
                out.add(standing(player, id, r, points(player, id), 0));
            }
        });
        DialogNetwork.INSTANCE.sendToPlayer(player, new ReputationPayloads.Standings(true, out));
    }

    /** The files or the settings changed: everybody's page may read differently now. */
    public static void definitionsChanged() {
        if (server != null) server.getPlayerList().getPlayers().forEach(Reputations::sendAll);
    }
}
