package net.ledok.npcsld.dialog.runtime;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Conversations put away mid-wait, stored at {@code world/data/npcs_ld/parked.dat} — one per player.
 * A session parked in a Wait / Wait For node is written here when the player disconnects, when the
 * server stops, or on {@code /npcs_ld dialog pause}, and picked back up on join or
 * {@code /npcs_ld dialog continue} — so a "come back when you are done" quest step survives however
 * long the player takes, relogs and restarts included.
 */
public final class ParkedSessionsData extends SavedData {
    private static final String NAME = PlayerFlagsData.DATA_DIR + "/parked";

    /**
     * Everything needed to re-arm a parked conversation. {@code groupPath} is the chain of group node
     * ids from the graph root down to where the wait lives; {@code waitNode} is empty for a pause taken
     * on a plain line (nothing armed — the line is just shown again). {@code remainingTicks} is what was
     * left of the wait's timeout, -1 for "waits forever" — parked time does not count against it.
     * {@code progress} holds each condition's completed amount ("3" of "mine 5 iron"), so counting
     * steps resume where they stood even after a restart cleared the in-memory tallies.
     */
    public record Parked(ResourceLocation graph, Optional<UUID> npc, Optional<ResourceLocation> style,
                         List<String> groupPath, Optional<String> waitNode, Optional<String> lineNode,
                         long remainingTicks, List<Long> progress, Vec3 anchorPos,
                         ResourceKey<Level> anchorDim) {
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
                Level.RESOURCE_KEY_CODEC.optionalFieldOf("dimension", Level.OVERWORLD).forGetter(Parked::anchorDim)
        ).apply(i, Parked::new));
    }

    private final Map<UUID, Parked> parked = new HashMap<>();

    public static ParkedSessionsData get(MinecraftServer server) {
        PlayerFlagsData.ensureDataDir(server);
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(ParkedSessionsData::new, ParkedSessionsData::load, null), NAME);
    }

    private static ParkedSessionsData load(CompoundTag tag, HolderLookup.Provider provider) {
        ParkedSessionsData data = new ParkedSessionsData();
        CompoundTag players = tag.getCompound("players");
        for (String key : players.getAllKeys()) {
            UUID uuid;
            try { uuid = UUID.fromString(key); } catch (IllegalArgumentException e) { continue; }
            Parked.CODEC.parse(NbtOps.INSTANCE, players.get(key))
                    .resultOrPartial(err -> NpcsLd.LOGGER.warn("Dropping unreadable parked conversation for {}: {}", key, err))
                    .ifPresent(p -> data.parked.put(uuid, p));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        CompoundTag players = new CompoundTag();
        parked.forEach((uuid, p) -> Parked.CODEC.encodeStart(NbtOps.INSTANCE, p).result()
                .ifPresent(t -> players.put(uuid.toString(), t)));
        tag.put("players", players);
        return tag;
    }

    /** For tests: the players with a parked conversation. */
    public Map<UUID, Parked> view() { return Map.copyOf(parked); }

    public @Nullable Parked peek(UUID player) { return parked.get(player); }

    public void put(UUID player, Parked p) {
        parked.put(player, p);
        setDirty();
    }

    /** Remove-and-return: a record is consumed by the restore attempt whether or not it succeeds. */
    public @Nullable Parked take(UUID player) {
        Parked p = parked.remove(player);
        if (p != null) setDirty();
        return p;
    }

    public boolean remove(UUID player) {
        boolean had = parked.remove(player) != null;
        if (had) setDirty();
        return had;
    }
}
