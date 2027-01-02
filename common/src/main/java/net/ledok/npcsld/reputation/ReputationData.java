package net.ledok.npcsld.reputation;

import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * What every player has earned with whom, stored at {@code world/data/npcs_ld/reputation.dat}. Points of a reputation
 * whose file is gone are kept: removing a file by mistake must not cost anybody a month of errands.
 */
public final class ReputationData extends net.ledok.npcsld.util.ModData {
    private static final String NAME = PlayerFlagsData.DATA_DIR + "/reputation";

    private final Map<UUID, Map<ResourceLocation, Integer>> points = new HashMap<>();

    public static ReputationData get(MinecraftServer server) {
        return open(server, NAME, ReputationData::new, ReputationData::load);
    }

    public static void onDisconnect(MinecraftServer server, UUID player) { get(server).playerLeaves(server, NAME, player); }

    static ReputationData load(CompoundTag tag, HolderLookup.Provider provider) {
        ReputationData data = new ReputationData();
        CompoundTag players = tag.getCompound("players");
        for (String key : players.getAllKeys()) {
            UUID uuid;
            try { uuid = UUID.fromString(key); } catch (IllegalArgumentException e) { continue; }
            CompoundTag entries = players.getCompound(key);
            Map<ResourceLocation, Integer> map = new HashMap<>();
            for (String k : entries.getAllKeys()) {
                ResourceLocation id = ResourceLocation.tryParse(k);
                if (id != null) map.put(id, entries.getInt(k));
            }
            data.points.put(uuid, map);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        CompoundTag players = new CompoundTag();
        for (UUID uuid : points.keySet()) {
            Tag entries = savePlayer(uuid);
            if (entries != null) players.put(uuid.toString(), entries);
        }
        tag.put("players", players);
        return tag;
    }

    @Override
    protected @Nullable Tag savePlayer(UUID player) {
        Map<ResourceLocation, Integer> map = points.getOrDefault(player, Map.of());
        if (map.isEmpty()) return null;
        CompoundTag entries = new CompoundTag();
        map.forEach((id, n) -> entries.putInt(id.toString(), n));
        return entries;
    }

    /** What is on record: a reputation that is not in here stands at its start, and is not known yet. */
    public Map<ResourceLocation, Integer> of(UUID player) {
        return Collections.unmodifiableMap(points.getOrDefault(player, Map.of()));
    }

    void put(UUID player, ResourceLocation id, int value) {
        Integer old = points.computeIfAbsent(player, k -> new HashMap<>()).put(id, value);
        if (old == null || old != value) setDirty();
    }

    boolean clear(UUID player, ResourceLocation id) {
        Map<ResourceLocation, Integer> map = points.get(player);
        boolean had = map != null && map.remove(id) != null;
        if (had) setDirty();
        return had;
    }
}
