package net.ledok.npcsld.quest;

import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.JournalPayloads;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Server side of the quest journal: what each player's journal, HUD list and NPC marks show. The quests themselves
 * belong to a <em>source</em> — an addon with quests of its own — which hands over its whole list whenever something in
 * it changed:
 * <pre>
 * QuestJournal.set(player, MY_SOURCE, entries);
 * </pre>
 * Call it from the server thread, on join and after every change; only the quests that differ from last time are sent,
 * so calling too often costs just the comparison. Sources never see each other's entries. A player no source ever spoke
 * to has no journal at all: its key does nothing, as on a server where NPCs only talk.
 */
public final class QuestJournal {
    private static final Map<UUID, Map<ResourceLocation, List<JournalEntry>>> SENT = new HashMap<>();

    private QuestJournal() {}

    /** Replace everything {@code source} shows to this player; an empty list takes its quests out of the journal. */
    public static void set(ServerPlayer player, ResourceLocation source, List<JournalEntry> entries) {
        Map<ResourceLocation, List<JournalEntry>> sent = SENT.computeIfAbsent(player.getUUID(), k -> new HashMap<>());
        List<JournalEntry> now = List.copyOf(entries);
        JournalPayloads.Entries news = news(source, sent.getOrDefault(source, List.of()), now);
        if (news == null) {
            if (sent.containsKey(source)) return;
            news = new JournalPayloads.Entries(source, Optional.of(List.of()), List.of()); // nothing yet, but there is a journal
        }
        sent.put(source, now);
        DialogNetwork.INSTANCE.sendToPlayer(player, news);
    }

    /** Whether this source has ever spoken to the player since they joined. */
    static boolean has(ServerPlayer player, ResourceLocation source) {
        return SENT.getOrDefault(player.getUUID(), Map.of()).containsKey(source);
    }

    /** What tells the client of {@code was} about {@code now}: the changed quests alone. Null when nothing did. */
    static JournalPayloads.@Nullable Entries news(ResourceLocation source, List<JournalEntry> was, List<JournalEntry> now) {
        Map<ResourceLocation, JournalEntry> before = new HashMap<>();
        for (JournalEntry e : was) before.put(e.id(), e);
        List<JournalEntry> changed = new ArrayList<>();
        for (JournalEntry e : now) {
            JournalEntry old = before.get(e.id());
            if (old == null || !old.sameAs(e)) changed.add(e);
        }
        List<ResourceLocation> order = now.stream().map(JournalEntry::id).toList();
        boolean sameOrder = order.equals(was.stream().map(JournalEntry::id).toList());
        return sameOrder && changed.isEmpty() ? null
                : new JournalPayloads.Entries(source, sameOrder ? Optional.empty() : Optional.of(order), changed);
    }

    /** The other half of {@link #news}: the list the client had, brought up to date. */
    public static List<JournalEntry> merge(List<JournalEntry> was, JournalPayloads.Entries news) {
        Map<ResourceLocation, JournalEntry> known = new HashMap<>();
        for (JournalEntry e : was) known.put(e.id(), e);
        for (JournalEntry e : news.changed()) known.put(e.id(), e);
        List<ResourceLocation> order = news.order().orElseGet(() -> was.stream().map(JournalEntry::id).toList());
        return order.stream().map(known::get).filter(Objects::nonNull).toList();
    }

    /** From the loader glue: a client starts every session with an empty journal. */
    public static void onDisconnect(ServerPlayer player) {
        SENT.remove(player.getUUID());
    }

    public static void onServerStopped() {
        SENT.clear();
    }
}
