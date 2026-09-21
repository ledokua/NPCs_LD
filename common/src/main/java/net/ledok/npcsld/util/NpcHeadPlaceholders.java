package net.ledok.npcsld.util;

import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * The {@code {npc_head}} placeholder: the face of the NPC who is talking, written and sized like
 * {@code {player_head}} ({@link HeadPlaceholders}). Unlike that one every viewer sees the same face: the client takes
 * the conversation's NPC (or a bubble's own NPC) when the text is displayed, and the face is drawn from that NPC's skin
 * setting. The server's {@link Placeholders} fill {@code {npc}} but leave this one alone.
 */
public final class NpcHeadPlaceholders extends HeadPlaceholders {
    private NpcHeadPlaceholders() {}

    public static final String OPENING = Kind.NPC.opening;
    public static final Pattern PATTERN = Kind.NPC.pattern;

    /** Validator messages for the {@code {npc_head}} placeholders in this text, each distinct message once. */
    public static List<String> problems(Component text, PlaceholderArgs.Surface surface) {
        return problems(text, surface, Kind.NPC);
    }
}
