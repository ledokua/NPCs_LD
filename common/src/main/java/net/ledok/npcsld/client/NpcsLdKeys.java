package net.ledok.npcsld.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;

/** The mod's key bindings; loader glue registers them with the Controls screen. */
public final class NpcsLdKeys {
    public static final String CATEGORY = "key.categories.npcs_ld";

    /**
     * Hide / show the pinned dialog panel. Unbound by default (no conflicts with other mods) and purely
     * cosmetic: the conversation keeps running — text keeps typing, auto-continue keeps pacing, the
     * server's wait keeps watching — and the panel comes back on its own when a new line arrives.
     */
    public static final KeyMapping TOGGLE_PINNED = new KeyMapping(
            "key.npcs_ld.toggle_pinned", InputConstants.UNKNOWN.getValue(), CATEGORY);

    /**
     * Opens the quest journal; with Shift held it hides or shows the quest list on the screen, so that one key to
     * remember is enough. Players who want the two apart bind {@link #TOGGLE_TRACKER}.
     */
    public static final KeyMapping JOURNAL = new KeyMapping("key.npcs_ld.journal", org.lwjgl.glfw.GLFW.GLFW_KEY_J, CATEGORY);

    /** Hide / show the quest list. Unbound by default: Shift with the journal's key does the same. */
    public static final KeyMapping TOGGLE_TRACKER = new KeyMapping(
            "key.npcs_ld.toggle_tracker", InputConstants.UNKNOWN.getValue(), CATEGORY);

    /** Everything above, for the loader glue. */
    public static final java.util.List<KeyMapping> ALL = java.util.List.of(TOGGLE_PINNED, JOURNAL, TOGGLE_TRACKER);

    private NpcsLdKeys() {}
}
