package net.ledok.npcsld.quest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.Set;
import java.util.UUID;

/**
 * What the flags cannot hold: counts, clocks, endings. Stored at {@code world/data/npcs_ld/quests.dat}. The flag of a quest
 * still decides where the player is in it; when the two disagree, {@link QuestEngine} brings this in line with the flag.
 */
public final class PlayerQuests extends net.ledok.npcsld.util.ModData {
    private static final String NAME = PlayerFlagsData.DATA_DIR + "/quests";
    static final long UNSEEN = Long.MIN_VALUE;

    /** A player's record of one quest; changed in place by {@link QuestEngine} alone. */
    public static final class Progress {
        private record Saved(int step, long[] counts, boolean[] met, boolean moved, int played, Optional<UUID> giver, Optional<String> outcome,
                             Optional<String> failure, long endedAt, int times, List<String> did, List<Long> seen, List<Integer> asks) {
            static final Codec<Saved> CODEC = RecordCodecBuilder.create(i -> i.group(
                    Codec.INT.optionalFieldOf("step", 0).forGetter(Saved::step),
                    Codec.LONG.listOf().xmap(l -> l.stream().mapToLong(Long::longValue).toArray(), a -> Arrays.stream(a).boxed().toList())
                            .optionalFieldOf("counts", new long[0]).forGetter(Saved::counts),
                    Codec.BOOL.listOf().xmap(Saved::unbox, Saved::box).optionalFieldOf("met", new boolean[0]).forGetter(Saved::met),
                    Codec.BOOL.optionalFieldOf("moved", false).forGetter(Saved::moved),
                    Codec.INT.optionalFieldOf("played", 0).forGetter(Saved::played),
                    UUIDUtil.CODEC.optionalFieldOf("giver").forGetter(Saved::giver),
                    Codec.STRING.optionalFieldOf("outcome").forGetter(Saved::outcome),
                    Codec.STRING.optionalFieldOf("failure").forGetter(Saved::failure),
                    Codec.LONG.optionalFieldOf("ended_at", 0L).forGetter(Saved::endedAt),
                    Codec.INT.optionalFieldOf("times", 0).forGetter(Saved::times),
                    Codec.STRING.listOf().optionalFieldOf("did", List.of()).forGetter(Saved::did),
                    Codec.LONG.listOf().optionalFieldOf("seen", List.of()).forGetter(Saved::seen),
                    Codec.INT.listOf().optionalFieldOf("asks", List.of()).forGetter(Saved::asks)
            ).apply(i, Saved::new));

            private static boolean[] unbox(List<Boolean> l) {
                boolean[] a = new boolean[l.size()];
                for (int i = 0; i < a.length; i++) a[i] = l.get(i);
                return a;
            }

            private static List<Boolean> box(boolean[] a) {
                List<Boolean> l = new java.util.ArrayList<>();
                for (boolean b : a) l.add(b);
                return l;
            }
        }

        /** What is counted so far, for operators. */
        public String progress() { return Arrays.toString(counts); }

        /** The step the counts below belong to; 0 while the quest is not under way. */
        int step;
        /** Per objective: how much of it is done. */
        long[] counts = new long[0];
        boolean[] met = new boolean[0];
        /** The step's way on has been taken; it is taken once. */
        boolean moved;
        /** Ticks of play since the quest was taken. */
        int played;
        @Nullable UUID giver;
        /** The ending it was completed with, last time. */
        @Nullable String outcome;
        /** Why it failed, last time: {@code time}, {@code death}, {@code closed}, or a quest_fail node's address. */
        @Nullable String failure;
        /** Wall clock, in milliseconds. */
        long endedAt;
        /** How often it was completed. */
        int times;
        /** The ids of the objectives done in it. */
        final Set<String> did = new TreeSet<>();
        /** Per objective: the highest running total seen so far, for conditions that count a player's whole life. */
        long[] seen = new long[0];
        /** Per objective: what was counted for it, see {@link QuestIndex.Step#asks}. Empty in records from before there was this. */
        List<Integer> asks = List.of();

        /** Start counting for a step that asks for this. */
        void arm(int step, List<Integer> asks) {
            this.step = step;
            moved = false;
            counts = new long[0];
            met = new boolean[0];
            seen = new long[0];
            this.asks = List.of();
            fit(asks);
        }

        /**
         * Match the step's objectives, after an edit or a reload: each keeps what was counted for it, wherever it stands now,
         * and one that asks for something else begins at nothing. Returns whether anything had to move.
         */
        boolean fit(List<Integer> now) {
            int n = now.size();
            if (asks.isEmpty() && counts.length == n && met.length == n && seen.length == n) asks = now;
            if (asks.equals(now) && counts.length == n && met.length == n && seen.length == n) return false;
            long[] counts = new long[n], seen = new long[n];
            boolean[] met = new boolean[n];
            Arrays.fill(seen, UNSEEN);
            List<Integer> left = new java.util.ArrayList<>(asks);
            for (int i = 0; i < n; i++) {
                int was = left.indexOf(now.get(i));
                if (was < 0) continue;
                left.set(was, null); // two that ask for the same are two
                if (was < this.counts.length) counts[i] = this.counts[was];
                if (was < this.met.length) met[i] = this.met[was];
                if (was < this.seen.length) seen[i] = this.seen[was];
            }
            this.counts = counts;
            this.met = met;
            this.seen = seen;
            asks = List.copyOf(now);
            return true;
        }

        public int step() { return step; }
        public boolean active() { return step > 0; }
        public Optional<String> outcome() { return Optional.ofNullable(outcome); }
        public int times() { return times; }

        private Saved saved() {
            return new Saved(step, counts, met, moved, played, Optional.ofNullable(giver), Optional.ofNullable(outcome),
                    Optional.ofNullable(failure), endedAt, times, List.copyOf(did),
                    Arrays.stream(seen).allMatch(s -> s == UNSEEN) ? List.of() : Arrays.stream(seen).boxed().toList(), asks);
        }

        private static Progress of(Saved s) {
            Progress p = new Progress();
            p.step = s.step;
            p.counts = s.counts;
            p.met = s.met;
            p.moved = s.moved;
            p.played = s.played;
            p.giver = s.giver.orElse(null);
            p.outcome = s.outcome.orElse(null);
            p.failure = s.failure.orElse(null);
            p.endedAt = s.endedAt;
            p.times = s.times;
            p.did.addAll(s.did);
            p.seen = s.seen.stream().mapToLong(Long::longValue).toArray();
            if (p.seen.length == 0) { // left out when nothing was seen yet
                p.seen = new long[p.counts.length];
                Arrays.fill(p.seen, UNSEEN);
            }
            p.asks = s.asks;
            return p;
        }
    }

    private final Map<UUID, Map<String, Progress>> players = new HashMap<>();

    public static PlayerQuests get(MinecraftServer server) {
        return open(server, NAME, PlayerQuests::new, PlayerQuests::load);
    }

    public static void onDisconnect(MinecraftServer server, UUID player) { get(server).playerLeaves(server, NAME, player); }

    static PlayerQuests load(CompoundTag tag, HolderLookup.Provider provider) {
        PlayerQuests data = new PlayerQuests();
        CompoundTag all = tag.getCompound("players");
        for (String key : all.getAllKeys()) {
            UUID uuid;
            try { uuid = UUID.fromString(key); } catch (IllegalArgumentException e) { continue; }
            CompoundTag quests = all.getCompound(key);
            Map<String, Progress> map = new LinkedHashMap<>();
            for (String quest : quests.getAllKeys()) {
                Progress.Saved.CODEC.parse(NbtOps.INSTANCE, quests.get(quest))
                        .resultOrPartial(err -> NpcsLd.LOGGER.warn("Bad progress of quest {} for {}: {}", quest, key, err))
                        .ifPresent(s -> map.put(quest, Progress.of(s)));
            }
            data.players.put(uuid, map);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        CompoundTag all = new CompoundTag();
        for (UUID uuid : players.keySet()) {
            Tag quests = savePlayer(uuid);
            if (quests != null) all.put(uuid.toString(), quests);
        }
        tag.put("players", all);
        return tag;
    }

    @Override
    protected @Nullable Tag savePlayer(UUID player) {
        CompoundTag quests = new CompoundTag();
        players.getOrDefault(player, Map.of()).forEach((quest, p) ->
                Progress.Saved.CODEC.encodeStart(NbtOps.INSTANCE, p.saved()).result().ifPresent(t -> quests.put(quest, t)));
        return quests.isEmpty() ? null : quests;
    }

    public @Nullable Progress of(UUID player, String quest) {
        return players.getOrDefault(player, Map.of()).get(quest);
    }

    Progress orNew(UUID player, String quest) {
        return players.computeIfAbsent(player, k -> new LinkedHashMap<>()).computeIfAbsent(quest, k -> new Progress());
    }

    void forget(UUID player, String quest) {
        Map<String, Progress> map = players.get(player);
        if (map != null && map.remove(quest) != null) setDirty();
    }
}
