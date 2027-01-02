package net.ledok.npcsld.dialog.runtime;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.ledok.npcsld.util.ModData;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Conversations put away mid-wait, stored at {@code world/data/npcs_ld/parked.dat} — a small stack per
 * player, newest on top. A session parked in a Wait / Wait For node is written here when the player
 * disconnects, when the server stops, when a different NPC's conversation cuts in, or on
 * {@code /npcs_ld dialog pause}; it is picked back up on join, when the conversation that interrupted
 * it ends, or on {@code /npcs_ld dialog continue} — so a "come back when you are done" quest step
 * survives however long the player takes, relogs, restarts and side chats included. Stacking is what
 * lets the interruptions nest (quest → shopkeeper → the shopkeeper's own wait → …): resuming unwinds
 * newest-first.
 */
public final class ParkedSessionsData extends ModData {
    private static final String NAME = PlayerFlagsData.DATA_DIR + "/parked";
    /** Beyond this many parked conversations for one player the oldest is dropped; a quest's own walks don't count, since the quest hangs on them. */
    private static final int MAX_PARKED = 8;

    /**
     * Everything needed to re-arm a parked conversation. {@code groupPath} is the chain of group node
     * ids from the graph root down to where the wait lives; {@code waitNode} is empty for a pause taken
     * on a plain line (nothing armed — the line is just shown again). {@code remainingTicks} is what was
     * left of the wait's timeout, -1 for "waits forever" — parked time does not count against it.
     * {@code progress} holds each condition's completed amount ("3" of "mine 5 iron"), so counting
     * steps resume where they stood even after a restart cleared the in-memory tallies.
     * {@code respawnedAway} marks a player who respawned and has not been back inside the wait's abandon
     * radius since, so a relog or restart does not turn a death into walking away.
     * {@code errand} is set for a quest's own walk: {@code <quest>@<the quest's flag>}, and the record is worthless once
     * the flag is another; {@code fresh} means it was put away before {@code lineNode} was ever reached, so it is walked
     * from there instead of shown again, or, with a {@code port}, from what that port of it leads to.
     */
    public record Parked(ResourceLocation graph, Optional<UUID> npc, Optional<ResourceLocation> style,
                         List<String> groupPath, Optional<String> waitNode, Optional<String> lineNode,
                         long remainingTicks, List<Long> progress, Vec3 anchorPos,
                         ResourceKey<Level> anchorDim, boolean respawnedAway,
                         Optional<String> errand, boolean fresh, Optional<String> port) {
        public static final Codec<Parked> CODEC = RecordCodecBuilder.create(i -> i.group(
                ResourceLocation.CODEC.fieldOf("graph").forGetter(Parked::graph),
                UUIDUtil.CODEC.optionalFieldOf("npc").forGetter(Parked::npc),
                ResourceLocation.CODEC.optionalFieldOf("style").forGetter(Parked::style),
                Codec.STRING.listOf().optionalFieldOf("groups", List.of()).forGetter(Parked::groupPath),
                Codec.STRING.optionalFieldOf("wait").forGetter(Parked::waitNode),
                Codec.STRING.optionalFieldOf("line").forGetter(Parked::lineNode),
                Codec.LONG.optionalFieldOf("remaining", -1L).forGetter(Parked::remainingTicks),
                Codec.LONG.listOf().optionalFieldOf("progress", List.of()).forGetter(Parked::progress),
                Vec3.CODEC.fieldOf("anchor").forGetter(Parked::anchorPos),
                Level.RESOURCE_KEY_CODEC.optionalFieldOf("dimension", Level.OVERWORLD).forGetter(Parked::anchorDim),
                Codec.BOOL.optionalFieldOf("respawned_away", false).forGetter(Parked::respawnedAway),
                Codec.STRING.optionalFieldOf("errand").forGetter(Parked::errand),
                Codec.BOOL.optionalFieldOf("fresh", false).forGetter(Parked::fresh),
                Codec.STRING.optionalFieldOf("port").forGetter(Parked::port)
        ).apply(i, Parked::new));

        /** A quest's own line, put away before it was ever shown. */
        private boolean unsaid() { return errand.isPresent() && fresh; }

        /** Another walk of the same quest, from when the quest stood elsewhere: it will never be gone on with. */
        private boolean outdates(Parked other) {
            return errand.isPresent() && other.errand.isPresent() && !errand.equals(other.errand) && quest(errand.get()).equals(quest(other.errand.get()));
        }

        private static String quest(String errand) { return errand.substring(0, Math.max(0, errand.lastIndexOf('@'))); }
    }

    /** Oldest first; the last element is the stack top (the most recently parked conversation). */
    private final Map<UUID, List<Parked>> parked = new HashMap<>();

    public static ParkedSessionsData get(MinecraftServer server) {
        return open(server, NAME, ParkedSessionsData::new, ParkedSessionsData::load);
    }

    public static void onDisconnect(MinecraftServer server, UUID player) { get(server).playerLeaves(server, NAME, player); }

    static ParkedSessionsData load(CompoundTag tag, HolderLookup.Provider provider) {
        ParkedSessionsData data = new ParkedSessionsData();
        CompoundTag players = tag.getCompound("players");
        for (String key : players.getAllKeys()) {
            UUID uuid;
            try { uuid = UUID.fromString(key); } catch (IllegalArgumentException e) { continue; }
            List<Parked> stack = new ArrayList<>();
            // One unreleased build stored a single record per player instead of a list; keep reading it.
            List<net.minecraft.nbt.Tag> entries = players.get(key) instanceof net.minecraft.nbt.ListTag list
                    ? List.copyOf(list) : List.of(players.get(key));
            for (net.minecraft.nbt.Tag entry : entries) {
                Parked.CODEC.parse(NbtOps.INSTANCE, entry)
                        .resultOrPartial(err -> NpcsLd.LOGGER.warn("Dropping unreadable parked conversation for {}: {}", key, err))
                        .ifPresent(stack::add);
            }
            if (!stack.isEmpty()) data.parked.put(uuid, stack);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        CompoundTag players = new CompoundTag();
        java.util.Set<UUID> all = new java.util.HashSet<>(parked.keySet());
        all.addAll(DialogSessions.unfinished());
        for (UUID uuid : all) {
            Tag list = savePlayer(uuid);
            if (list != null) players.put(uuid.toString(), list);
        }
        tag.put("players", players);
        wroteUnfinished = !DialogSessions.unfinished().isEmpty();
        return tag;
    }

    /** The file names a conversation as put away that was still going on: once it is over, the file has to say so. */
    private boolean wroteUnfinished;

    /** With the conversation that waits, or the quest's walk that is on the screen, this moment: were the server to stop dead, nobody would take it up again. */
    @Override
    protected @Nullable Tag savePlayer(UUID player) {
        List<Parked> stack = new ArrayList<>(parked.getOrDefault(player, List.of()));
        Parked now = DialogSessions.unfinished(player);
        if (now != null) stack.add(now);
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (Parked p : stack) Parked.CODEC.encodeStart(NbtOps.INSTANCE, p).result().ifPresent(list::add);
        return list.isEmpty() ? null : list;
    }

    /** What is under way changes without a word to this. */
    @Override
    public boolean isDirty() { return super.isDirty() || wroteUnfinished || !DialogSessions.unfinished().isEmpty(); }

    /** For tests: every player's stack, oldest first. */
    public Map<UUID, List<Parked>> view() { return Map.copyOf(parked); }

    /** The most recently parked conversation, or null. */
    public @Nullable Parked peek(UUID player) {
        List<Parked> stack = parked.get(player);
        return stack == null ? null : stack.get(stack.size() - 1);
    }

    public void push(UUID player, Parked p) {
        List<Parked> stack = parked.computeIfAbsent(player, u -> new ArrayList<>());
        stack.removeIf(p::outdates);
        stack.add(p);
        if (stack.stream().filter(x -> x.errand().isEmpty()).count() > MAX_PARKED) {
            for (int i = 0; i < stack.size(); i++) if (stack.get(i).errand().isEmpty()) { stack.remove(i); break; }
        }
        setDirty();
    }

    /** Remove-and-return, oldest first, what quests had to put away because the player was dead. */
    public List<Parked> takeUnbegun(UUID player) {
        List<Parked> stack = parked.get(player);
        if (stack == null) return List.of();
        List<Parked> out = stack.stream().filter(p -> p.port().isPresent()).toList();
        if (out.isEmpty()) return out;
        stack.removeAll(out);
        if (stack.isEmpty()) parked.remove(player);
        setDirty();
        return out;
    }

    /** Whether a quest has something to say that it never got to. */
    public boolean hasUnsaid(UUID player) {
        return parked.getOrDefault(player, List.of()).stream()
                .anyMatch(p -> p.unsaid() && net.ledok.npcsld.dialog.DialogManager.get().isWhole(p.graph()));
    }

    /** What quests never got to say comes next, before what is on top now. */
    void raiseUnsaid(UUID player) {
        List<Parked> stack = parked.get(player);
        if (stack == null) return;
        stack.sort(java.util.Comparator.comparing(Parked::unsaid)); // stable: false before true, and the last is the top
        setDirty();
    }

    /** Back under everything else: records whose dialog can't be read just now. */
    void putBack(UUID player, List<Parked> newestFirst) {
        if (newestFirst.isEmpty()) return;
        List<Parked> stack = parked.computeIfAbsent(player, u -> new ArrayList<>());
        for (Parked p : newestFirst) stack.add(0, p);
        setDirty();
    }

    /** Remove-and-return the top record: consumed by the restore attempt whether or not it succeeds. */
    public @Nullable Parked pop(UUID player) {
        List<Parked> stack = parked.get(player);
        if (stack == null) return null;
        Parked p = stack.remove(stack.size() - 1);
        if (stack.isEmpty()) parked.remove(player);
        setDirty();
        return p;
    }

    /**
     * Drop every parked record of {@code graph}: a fresh start of that dialog supersedes them — a stale
     * step resuming later would re-run actions (rewards!) the fresh walk already handed out. A quest's own walk stays:
     * the player talking to the NPC anew does not do the quest's part, and a changed quest makes it worthless by itself.
     */
    public void dropGraph(UUID player, ResourceLocation graph) {
        List<Parked> stack = parked.get(player);
        if (stack == null || !stack.removeIf(p -> p.graph().equals(graph) && p.errand().isEmpty())) return;
        if (stack.isEmpty()) parked.remove(player);
        setDirty();
    }

    /** Drop the player's whole stack ({@code /npcs_ld dialog end}); returns what was in it. */
    public List<Parked> clear(UUID player) {
        List<Parked> had = parked.remove(player);
        if (had != null) setDirty();
        return had == null ? List.of() : had;
    }
}
