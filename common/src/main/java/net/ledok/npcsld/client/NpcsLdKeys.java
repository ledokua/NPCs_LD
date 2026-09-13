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

    private NpcsLdKeys() {}
}
