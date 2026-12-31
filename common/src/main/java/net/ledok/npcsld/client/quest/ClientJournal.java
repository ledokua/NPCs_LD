package net.ledok.npcsld.client.quest;

import net.ledok.npcsld.network.JournalPayloads;
import net.ledok.npcsld.quest.JournalEntry;
import net.minecraft.core.GlobalPos;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** What the server last said of this player's quests, and what moved in them just now. */
public final class ClientJournal {
    /** @param quest a quest just taken (or its next part); otherwise something in it was done */
    record Change(boolean quest, Set<Integer> objectives, long atMs) {}

    private static final Map<ResourceLocation, List<JournalEntry>> SOURCES = new LinkedHashMap<>();
    /** What moved in each quest last, for the list to light it up. */
    private static final Map<ResourceLocation, Change> CHANGES = new HashMap<>();
    /** Quests with something not looked at yet in the journal. */
    private static final Set<ResourceLocation> NEW = new HashSet<>();
    private static int version;

    private ClientJournal() {}

    public static void handle(JournalPayloads.Entries payload) {
        server();
        List<JournalEntry> was = SOURCES.get(payload.source());
        List<JournalEntry> now = net.ledok.npcsld.quest.QuestJournal.merge(was == null ? List.of() : was, payload);
        SOURCES.put(payload.source(), now);
        if (was != null) compare(was, now); // the first list is what the player already had, not news
        Set<ResourceLocation> known = new HashSet<>();
        for (JournalEntry e : all()) known.add(e.id());
        CHANGES.keySet().retainAll(known);
        NEW.retainAll(known);
        version++;
    }

    private static void compare(List<JournalEntry> was, List<JournalEntry> now) {
        Map<ResourceLocation, JournalEntry> before = new HashMap<>();
        for (JournalEntry e : was) before.put(e.id(), e);
        long ms = System.currentTimeMillis();
        for (JournalEntry e : now) {
            JournalEntry old = before.get(e.id());
            Change change = change(old, e, ms);
            if (change != null) {
                CHANGES.put(e.id(), change);
                if (change.quest()) JournalPrefs.taken();
            }
            if (old == null ? e.status() != JournalEntry.Status.LOCKED && !e.status().over()
                    : old.status() != e.status() && e.status() != JournalEntry.Status.LOCKED) {
                NEW.add(e.id());
            }
            if (e.status().over() && old != null && old.status() != e.status()) JournalPrefs.forget(e.id());
        }
    }

    /** What moved between two views of a quest; null when nothing the player should notice did. */
    static @Nullable Change change(@Nullable JournalEntry old, JournalEntry e, long ms) {
        if (!e.status().taken()) return null;
        if (old == null || !old.status().taken() || !sameTasks(old, e)) return new Change(true, Set.of(), ms);
        Set<Integer> moved = new HashSet<>();
        for (int i = 0; i < e.objectives().size(); i++) {
            if (e.objectives().get(i).current() > old.objectives().get(i).current()) moved.add(i);
        }
        return moved.isEmpty() && old.status() == e.status() ? null : new Change(false, moved, ms);
    }

    private static boolean sameTasks(JournalEntry a, JournalEntry b) {
        if (a.objectives().size() != b.objectives().size()) return false;
        for (int i = 0; i < a.objectives().size(); i++) {
            JournalEntry.Objective x = a.objectives().get(i), y = b.objectives().get(i);
            if (x.amount() != y.amount() || !x.text().equals(y.text())) return false;
        }
        return true;
    }

    /** Changes whenever the quests do. */
    static int version() { return version; }

    static List<JournalEntry> all() {
        List<JournalEntry> out = new ArrayList<>();
        SOURCES.values().forEach(out::addAll);
        return out;
    }

    /** Whether the server keeps a journal for this player, though it may be empty now. */
    static boolean kept() { return !SOURCES.isEmpty(); }

    /** Whether this source has any quest in the journal now: an addon with a list of its own can step back. */
    public static boolean has(ResourceLocation source) {
        return SOURCES.getOrDefault(source, List.of()).stream().anyMatch(e -> !e.mapOnly());
    }

    static @Nullable JournalEntry get(@Nullable ResourceLocation id) {
        for (JournalEntry e : all()) if (e.id().equals(id)) return e;
        return null;
    }

    static @Nullable Change change(ResourceLocation id) { return CHANGES.get(id); }

    static boolean isNew(ResourceLocation id) { return NEW.contains(id); }

    static void seen(ResourceLocation id) {
        if (NEW.remove(id)) version++;
    }

    private static @Nullable Object connection;

    /** Behind a proxy a player goes over to another server without a disconnect: what the last one said is void there. */
    static void server() {
        Object now = Minecraft.getInstance().getConnection();
        if (now == null || now == connection) return;
        if (connection != null) onDisconnected();
        connection = now;
    }

    public static void onDisconnected() {
        connection = null;
        SOURCES.clear();
        CHANGES.clear();
        NEW.clear();
        version++;
        QuestTrackerHud.clear();
        QuestMarks.clear();
        QuestNotices.clear();
        ClientStandings.clear();
    }

    // ---------------------------------------------------------------- the way

    /** Where a place is now: the living NPC when this client has it, else where it was last seen; null in another dimension. */
    static @Nullable Vec3 position(JournalEntry.Place place) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        Entity npc = place.npc().map(QuestMarks::entity).orElse(null);
        if (npc != null) return npc.position();
        GlobalPos at = place.at().orElse(null);
        return at == null || !at.dimension().equals(mc.level.dimension()) ? null : Vec3.atBottomCenterOf(at.pos());
    }

    /** @param metres how far, or -1 in another dimension; {@code turn} is radians clockwise from where the player looks */
    record Way(int metres, float turn) {}

    static @Nullable Way way(JournalEntry.Place place) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        Vec3 to = position(place);
        if (to == null) return place.at().isPresent() ? new Way(-1, 0) : null;
        return way(mc.player.position(), mc.gameRenderer.getMainCamera().getYRot(), to);
    }

    static Way way(Vec3 from, float yawDegrees, Vec3 to) {
        Vec3 d = to.subtract(from);
        // Yaw 0 looks at +Z (south) and grows clockwise seen from above, so +X (east) is at -90.
        double bearing = Math.toDegrees(Math.atan2(-d.x, d.z));
        return new Way((int) Math.round(d.length()), (float) Math.toRadians(Mth.wrapDegrees(bearing - yawDegrees)));
    }

    static @Nullable UUID npc(@Nullable JournalEntry.Place place) {
        return place == null ? null : place.npc().orElse(null);
    }
}
