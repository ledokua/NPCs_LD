package net.ledok.npcsld.util;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * A file of ours in the world's data folder. It differs from a plain {@link SavedData} in two ways:
 * <ul>
 *   <li>It is never half written: the new file takes the old one's place in one go, and the one before stays beside it as
 *       {@code .dat_old}, which is used when the newest can't be read.</li>
 *   <li>A player who leaves has their part written at once, like vanilla does with the player file. Otherwise a crash before
 *       the next autosave would leave them with the reward in the inventory and the quest still open.</li>
 * </ul>
 */
public abstract class ModData extends SavedData {
    private static final String PLAYERS = "players";

    /**
     * The players' part as it went to disk last. Everybody who is online keeps this state in the file until the autosave
     * writes their player file too: what they have got since then is in neither.
     */
    private CompoundTag written = new CompoundTag();

    /** A player's part of {@code players}, or null when there is nothing to keep of them. Files without players never ask. */
    protected @Nullable Tag savePlayer(UUID player) { return null; }

    /** The data of this name, read on first use. */
    protected static <T extends ModData> T open(MinecraftServer server, String name, Supplier<T> fresh,
                                                BiFunction<CompoundTag, HolderLookup.Provider, T> load) {
        DimensionDataStorage storage = server.overworld().getDataStorage();
        BiFunction<CompoundTag, HolderLookup.Provider, T> remembering = (tag, provider) -> {
            T data = load.apply(tag, provider);
            ((ModData) data).written = tag.getCompound(PLAYERS).copy();
            return data;
        };
        T there = storage.get(new Factory<>(fresh, remembering, null), name);
        if (there != null) return there;
        PlayerFlagsData.ensureDataDir(server);
        Path file = file(server, name);
        if (Files.exists(file)) there = rescue(file, tag -> remembering.apply(tag, server.registryAccess()));
        if (there == null) there = fresh.get();
        storage.set(name, there);
        return there;
    }

    private static Path file(MinecraftServer server, String name) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(name + ".dat");
    }

    private static Path old(Path file) { return file.resolveSibling(file.getFileName() + "_old"); }

    /** {@code file} is there and can't be read: put it aside, and go on with the one before it. Null when that is no good either. */
    static <T extends ModData> @Nullable T rescue(Path file, java.util.function.Function<CompoundTag, T> load) {
        T data = null;
        try {
            if (Files.exists(old(file))) data = load.apply(NbtIo.readCompressed(old(file), NbtAccounter.unlimitedHeap()).getCompound("data"));
        } catch (IOException | RuntimeException e) {
            NpcsLd.LOGGER.error("{} can't be read either", old(file), e);
        }
        Path aside = file.resolveSibling(file.getFileName() + ".broken-" + System.currentTimeMillis());
        try {
            Files.move(file, aside);
        } catch (IOException e) {
            NpcsLd.LOGGER.error("Could not put {} aside", file, e);
        }
        if (data != null) data.setDirty();
        NpcsLd.LOGGER.error("{} can't be read and is kept as {}; going on with {}", file, aside.getFileName(), data != null ? "the one saved before it" : "nothing");
        return data;
    }

    @Override
    public void save(File file, HolderLookup.Provider provider) {
        if (!isDirty()) return;
        CompoundTag data = save(new CompoundTag(), provider);
        if (!write(file.toPath(), data)) return; // still dirty: the next autosave tries again
        written = data.getCompound(PLAYERS);
        setDirty(false);
    }

    /**
     * A player leaves, and vanilla is about to write their player file: bring their part of this file up to date, and nobody
     * else's.
     */
    protected final void playerLeaves(MinecraftServer server, String name, UUID player) { playerLeaves(file(server, name), player); }

    final void playerLeaves(Path file, UUID player) {
        Tag now = savePlayer(player);
        String key = player.toString();
        if (Objects.equals(now, written.get(key))) return;
        if (now == null) written.remove(key);
        else written.put(key, now);
        CompoundTag data = new CompoundTag();
        data.put(PLAYERS, written);
        write(file, data);
    }

    private static boolean write(Path file, CompoundTag data) {
        CompoundTag root = new CompoundTag();
        root.put("data", data);
        NbtUtils.addCurrentDataVersion(root);
        Path next = file.resolveSibling(file.getFileName() + "_new");
        try {
            NbtIo.writeCompressed(root, next);
            if (Files.exists(file)) Files.copy(file, old(file), StandardCopyOption.REPLACE_EXISTING);
            replace(next, file);
            return true;
        } catch (IOException e) {
            NpcsLd.LOGGER.error("Could not save {}", file, e);
            return false;
        }
    }

    /** {@code next} takes the place of {@code file}, which is never missing or half there. */
    static void replace(Path next, Path file) throws IOException {
        try {
            Files.move(next, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(next, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
