package net.ledok.npcsld.quest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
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
public final class PlayerQuests extends SavedData {
    private static final String NAME = PlayerFlagsData.DATA_DIR + "/quests";
    static final long UNSEEN = Long.MIN_VALUE;

    /** A player's record of one quest; changed in place by {@link QuestEngine} alone. */
    public static final class Progress {
        private record Saved(int step, long[] counts, boolean[] met, boolean moved, int played, Optional<UUID> giver, Optional<String> outcome,
                             Optional<String> failure, long endedAt, int times, List<String> did, List<Long> seen) {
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
                    Codec.LONG.listOf().optionalFieldOf("seen", List.of()).forGetter(Saved::seen)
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

        /** Start counting for a step with this many objectives. */
        void arm(int step, int objectives) {
            this.step = step;
            moved = false;
            size(objectives, true);
        }

        /** Match the number of objectives, after an edit or a reload, keeping what still has its place. */
        void size(int objectives, boolean fresh) {
            counts = fresh ? new long[objectives] : Arrays.copyOf(counts, objectives);
            met = fresh ? new boolean[objectives] : Arrays.copyOf(met, objectives);
            if (fresh || seen.length != objectives) {
                seen = new long[objectives];
                Arrays.fill(seen, UNSEEN);
            }
        }

        public int step() { return step; }
        public boolean active() { return step > 0; }
        public Optional<String> outcome() { return Optional.ofNullable(outcome); }
        public int times() { return times; }

        private Saved saved() {
            return new Saved(step, counts, met, moved, played, Optional.ofNullable(giver), Optional.ofNullable(outcome),
                    Optional.ofNullable(failure), endedAt, times, List.copyOf(did),
                    Arrays.stream(seen).allMatch(s -> s == UNSEEN) ? List.of() : Arrays.stream(seen).boxed().toList());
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
            return p;
        }
    }

    private final Map<UUID, Map<String, Progress>> players = new HashMap<>();

    public static PlayerQuests get(MinecraftServer server) {
        PlayerFlagsData.ensureDataDir(server);
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(PlayerQuests::new, PlayerQuests::load, null), NAME);
    }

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
        players.forEach((uuid, map) -> {
            CompoundTag quests = new CompoundTag();
            map.forEach((quest, p) -> Progress.Saved.CODEC.encodeStart(NbtOps.INSTANCE, p.saved()).result().ifPresent(t -> quests.put(quest, t)));
            if (!quests.isEmpty()) all.put(uuid.toString(), quests);
        });
        tag.put("players", all);
        return tag;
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
