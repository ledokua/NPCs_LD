package net.ledok.npcsld.client.quest;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.ledok.npcsld.NpcsLd;
import net.ledok.vectorlib.platform.Services;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * This player's own choices about the journal and the HUD list, in {@code config/npcs_ld/journal.json}. Client-only:
 * the server never needs to know what somebody keeps on their screen.
 */
public final class JournalPrefs {
    /** When the HUD list is on the screen. */
    public enum Show { ALWAYS, CHANGES, HIDDEN }

    public enum Side { LEFT, RIGHT }

    /** The file's shape. Fields missing from an older file keep the defaults here. */
    static final class Data {
        Show show = Show.ALWAYS;
        Side side = Side.LEFT;
        /** Where the list starts, in percent of the window's height. */
        int top = 16;
        /** Percent of the normal size. */
        int size = 100;
        /** How dark the panel behind the text is, in percent. */
        int backdrop = 55;
        /** How many quests the list names at most. */
        int quests = 3;
        boolean marks = true;
        /** Quests completed and failed, and changes of reputation, at the top of the screen. */
        boolean notices = true;
        /** The map keeps the quests that are over. */
        boolean mapFinished = true;
        /** Quests the player took off the screen; everything else taken is on it. */
        Set<String> unpinned = new LinkedHashSet<>();
        /** How many times the key hint under the list has been seen. */
        int hints = 0;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    /** Taken-off quests remembered at most: finished ones are forgotten only while their quest is in the journal. */
    private static final int UNPINNED_MAX = 200;

    static final int QUESTS_MAX = 8;

    private static Data data;
    /** What "show" returns to after the hide key. */
    private static Show lastShown = Show.ALWAYS;
    private static int version;

    private JournalPrefs() {}

    private static Path file() {
        return Services.PLATFORM.getConfigDirectory().resolve(NpcsLd.MOD_ID).resolve("journal.json");
    }

    static Data get() {
        if (data == null) {
            try {
                data = Files.exists(file()) ? sane(GSON.fromJson(Files.readString(file()), Data.class)) : new Data();
            } catch (IOException | JsonParseException e) {
                NpcsLd.LOGGER.warn("Could not read the journal's settings, using defaults", e);
                data = new Data();
            }
            if (data.show != Show.HIDDEN) lastShown = data.show;
        }
        return data;
    }

    /** A file edited by hand may hold anything, an empty one nothing at all. */
    static Data sane(Data d) {
        if (d == null) return new Data();
        if (d.show == null) d.show = Show.ALWAYS;
        if (d.side == null) d.side = Side.LEFT;
        if (d.unpinned == null) d.unpinned = new LinkedHashSet<>();
        d.top = Mth.clamp(d.top, 0, 70);
        d.quests = Mth.clamp(d.quests, 1, QUESTS_MAX);
        d.size = Mth.clamp(d.size, 60, 160);
        d.backdrop = Mth.clamp(d.backdrop, 0, 100);
        return d;
    }

    /** Changes with every setting, for whatever is drawn from them. */
    static int version() { return version; }

    /** A slider still being dragged: shown at once, written when it is let go. */
    static void touched() { version++; }

    static void changed() {
        version++;
        try {
            Files.createDirectories(file().getParent());
            net.ledok.npcsld.util.LocalFiles.write(file(), GSON.toJson(get()));
        } catch (IOException e) {
            NpcsLd.LOGGER.warn("Could not save the journal's settings", e);
        }
    }

    /** The settings as they come; which quests stay off the screen isn't one of them. */
    static void reset() {
        Data now = get(), fresh = new Data();
        now.show = lastShown = fresh.show;
        now.side = fresh.side;
        now.top = fresh.top;
        now.size = fresh.size;
        now.backdrop = fresh.backdrop;
        now.quests = fresh.quests;
        now.marks = fresh.marks;
        now.notices = fresh.notices;
        now.mapFinished = fresh.mapFinished;
        changed();
    }

    /** Counts the quests taken until the keys under the list have been named often enough. */
    static void taken() {
        if (get().hints <= QuestTrackerHud.HINTS) {
            get().hints++;
            changed();
        }
    }

    static void show(Show show) {
        if (show != Show.HIDDEN) lastShown = show;
        get().show = show;
        changed();
    }

    /** The hide key: away with the list, or back to how it was. */
    static Show toggle() {
        show(get().show == Show.HIDDEN ? lastShown : Show.HIDDEN);
        return get().show;
    }

    static boolean pinned(ResourceLocation quest) {
        return !get().unpinned.contains(quest.toString());
    }

    static void pin(ResourceLocation quest, boolean on) {
        Set<String> off = get().unpinned;
        if (on ? !off.remove(quest.toString()) : !off.add(quest.toString())) return;
        while (off.size() > UNPINNED_MAX) off.remove(off.iterator().next());
        changed();
    }

    /** This one alone on the screen, of all those given. */
    static void pinOnly(ResourceLocation quest, java.util.Collection<ResourceLocation> all) {
        all.forEach(q -> get().unpinned.add(q.toString()));
        get().unpinned.remove(quest.toString());
        changed();
    }

    /** A quest that is over may be given again some day, and then it is a new one. */
    static void forget(ResourceLocation quest) {
        if (get().unpinned.remove(quest.toString())) changed();
    }
}
