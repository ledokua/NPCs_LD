package net.ledok.npcsld.client.quest;

import net.ledok.npcsld.client.NpcsLdKeys;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** The journal's keys in the world, and the marks that follow the NPCs around. */
public final class JournalKeys {
    private JournalKeys() {}

    /** Every client tick, whatever is on the screen. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientJournal.server();
        QuestMarks.tick();
        while (NpcsLdKeys.TOGGLE_TRACKER.consumeClick()) if (there()) toggle(mc);
        while (NpcsLdKeys.JOURNAL.consumeClick()) {
            if (mc.screen == null && mc.player != null && there()) mc.setScreen(new QuestJournalScreen());
        }
    }

    /** {@code /npcs_ld journal}: unlike a key pressed by chance, it deserves an answer when there is none. */
    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        if (there()) mc.setScreen(new QuestJournalScreen());
        else if (mc.player != null) mc.player.displayClientMessage(Component.translatable("npcs_ld.journal.none"), false);
    }

    /** On a server without quests and reputations the keys do nothing: there is no journal to open. */
    private static boolean there() { return ClientJournal.kept() || !ClientStandings.all().isEmpty(); }

    /**
     * A key as the player should read it. A Cyrillic layout names J with its own letter, which looks just
     * like the Latin O; such keyboards have both letters printed, so the Latin one is the clear one.
     */
    static Component name(KeyMapping key) {
        Component name = key.getTranslatedKeyMessage();
        String text = name.getString();
        String saved = key.saveString();
        boolean foreign = text.length() == 1 && Character.UnicodeScript.of(text.charAt(0)) != Character.UnicodeScript.LATIN;
        return foreign && saved.matches("key\\.keyboard\\.[a-z]")
                ? Component.literal(saved.substring(saved.length() - 1).toUpperCase(java.util.Locale.ROOT)) : name;
    }

    /** Says what happened: with no quest under way the list would look the same either way. */
    private static void toggle(Minecraft mc) {
        boolean hidden = JournalPrefs.toggle() == JournalPrefs.Show.HIDDEN;
        mc.gui.setOverlayMessage(Component.translatable(hidden ? "npcs_ld.journal.now_hidden" : "npcs_ld.journal.now_shown"), false);
    }
}
