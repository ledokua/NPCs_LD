package net.ledok.npcsld.util;

import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * The {@code {player_head}} placeholder: the viewing player's own face drawn in dialog text (see the client's
 * {@code InlineIcons}) — inline at line height, or, written with a size or position ({@code |32x32|left}), as a block
 * on a line of its own, the way {@code {image:}} is. Resolved on each client from its own player's skin, so in a
 * speech bubble every viewer sees their own face, as each reads their own name for {@code {player}}. The server
 * leaves it alone and only checks how it is written. Parsing is shared with {@code {npc_head}} ({@link HeadPlaceholders}).
 */
public final class PlayerHeadPlaceholders extends HeadPlaceholders {
    private PlayerHeadPlaceholders() {}

    public static final String OPENING = Kind.PLAYER.opening;
    public static final Pattern PATTERN = Kind.PLAYER.pattern;

    /** Validator messages for the {@code {player_head}} placeholders in this text, each distinct message once. */
    public static List<String> problems(Component text, PlaceholderArgs.Surface surface) {
        return problems(text, surface, Kind.PLAYER);
    }
}
