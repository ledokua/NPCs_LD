package net.ledok.npcsld.util;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** What is in the file after a save, after a player left, and after a crash in the middle of writing. */
class ModDataTest {
    private static final UUID A = new UUID(0, 1), B = new UUID(0, 2);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final class Words extends ModData {
        final Map<UUID, String> words = new TreeMap<>();

        @Override protected Tag savePlayer(UUID player) { return words.containsKey(player) ? StringTag.valueOf(words.get(player)) : null; }

        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
            CompoundTag players = new CompoundTag();
            words.keySet().forEach(u -> players.put(u.toString(), savePlayer(u)));
            tag.put("players", players);
            return tag;
        }

        static Words load(CompoundTag tag) {
            Words w = new Words();
            CompoundTag players = tag.getCompound("players");
            players.getAllKeys().forEach(k -> w.words.put(UUID.fromString(k), players.getString(k)));
            return w;
        }
    }

    private static Map<UUID, String> read(Path file) throws IOException {
        return Words.load(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data")).words;
    }

    @Test
    void onlyWhoLeavesIsBroughtUpToDate(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("words.dat");
        Words w = new Words();
        w.words.put(A, "one");
        w.words.put(B, "one");
        w.setDirty();
        w.save(file.toFile(), null);
        w.words.put(A, "two");
        w.words.put(B, "two");
        w.setDirty();
        w.playerLeaves(file, A);
        assertEquals(Map.of(A, "two", B, "one"), read(file));
        assertTrue(w.isDirty(), "the autosave still has to write the other one");
        w.words.remove(A);
        w.playerLeaves(file, A);
        assertEquals(Map.of(B, "one"), read(file), "nothing left to keep of them");
        w.save(file.toFile(), null);
        assertEquals(Map.of(B, "two"), read(file));
    }

    @Test
    void aBrokenFileIsKeptAndTheOneBeforeItUsed(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("words.dat");
        Words w = new Words();
        for (String word : new String[] { "one", "two" }) {
            w.words.put(A, word);
            w.setDirty();
            w.save(file.toFile(), null);
        }
        Files.write(file, new byte[] { 1, 2, 3 });
        Words back = ModData.rescue(file, Words::load);
        assertNotNull(back);
        assertEquals(Map.of(A, "one"), back.words);
        assertTrue(back.isDirty(), "so that the next autosave writes a good file again");
        assertFalse(Files.exists(file));
        try (var files = Files.list(dir)) {
            assertEquals(1, files.filter(f -> f.getFileName().toString().startsWith("words.dat.broken-")).count(), "what was broken is still there to look at");
        }
    }

    @Test
    void withNothingToFallBackOnItBeginsAnew(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("words.dat");
        Files.write(file, new byte[] { 1, 2, 3 });
        assertNull(ModData.rescue(file, Words::load));
    }
}
