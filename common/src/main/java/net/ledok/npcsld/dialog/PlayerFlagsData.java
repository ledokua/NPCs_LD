package net.ledok.npcsld.dialog;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.util.ModData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * All players' dialog flags for this world, stored at {@code world/data/npcs_ld/flags.dat}.
 */
public final class PlayerFlagsData extends ModData {
    /** Sub-folder inside {@code world/data/} that holds every NPCs_LD saved-data file. */
    public static final String DATA_DIR = NpcsLd.MOD_ID;
    private static final String NAME = DATA_DIR + "/flags";

    private final Map<UUID, Map<String, String>> flags = new HashMap<>();

    public static PlayerFlagsData get(MinecraftServer server) {
        return open(server, NAME, PlayerFlagsData::new, PlayerFlagsData::load);
    }

    /** See {@link ModData}: what this player has must be on disk when their player file is. */
    public static void onDisconnect(MinecraftServer server, UUID player) { get(server).playerLeaves(server, NAME, player); }

    /** The server whose folder is there: asking the disk again with every flag read would cost a busy server whole ticks. */
    private static java.lang.ref.WeakReference<MinecraftServer> ensured = new java.lang.ref.WeakReference<>(null);

    /** Vanilla writes {@code data/<name>.dat} without creating parent folders. */
    public static void ensureDataDir(MinecraftServer server) {
        if (ensured.get() == server) return;
        Path dir = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATA_DIR);
        try {
            Files.createDirectories(dir);
            ensured = new java.lang.ref.WeakReference<>(server);
        } catch (IOException e) {
            NpcsLd.LOGGER.error("Could not create {}", dir, e);
        }
    }

    public static Path worldDataDir(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATA_DIR);
    }

    private static PlayerFlagsData load(CompoundTag tag, HolderLookup.Provider provider) {
        PlayerFlagsData data = new PlayerFlagsData();
        CompoundTag players = tag.getCompound("players");
        for (String key : players.getAllKeys()) {
            UUID uuid;
            try { uuid = UUID.fromString(key); } catch (IllegalArgumentException e) { continue; }
            CompoundTag entries = players.getCompound(key);
            Map<String, String> map = new HashMap<>();
            for (String k : entries.getAllKeys()) map.put(k, entries.getString(k));
            data.flags.put(uuid, map);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        CompoundTag players = new CompoundTag();
        for (UUID uuid : flags.keySet()) {
            Tag entries = savePlayer(uuid);
            if (entries != null) players.put(uuid.toString(), entries);
        }
        tag.put("players", players);
        return tag;
    }

    @Override
    protected @Nullable Tag savePlayer(UUID player) {
        Map<String, String> map = flags.getOrDefault(player, Map.of());
        if (map.isEmpty()) return null;
        CompoundTag entries = new CompoundTag();
        map.forEach(entries::putString);
        return entries;
    }

    /** A live {@link DialogFlags} view for one player; writes mark the data dirty. */
    public DialogFlags forPlayer(UUID uuid) {
        return new DialogFlags() {
            private Map<String, String> map() {
                return flags.computeIfAbsent(uuid, u -> new HashMap<>());
            }

            @Override public Optional<String> get(String key) { return Optional.ofNullable(map().get(key)); }
            @Override public void set(String key, String value) { map().put(key, value); setDirty(); }
            @Override public void clear(String key) { if (map().remove(key) != null) setDirty(); }
            @Override public Map<String, String> view() { return Collections.unmodifiableMap(map()); }
        };
    }

    public void clearAll(UUID uuid) {
        if (flags.remove(uuid) != null) setDirty();
    }

}
