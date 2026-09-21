package net.ledok.npcsld.util;

import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What {@code {player_head}} and {@code {npc_head}} share: a face drawn in dialog text (see the client's
 * {@code InlineIcons}) — inline at line height, or, written with a size or position ({@code |32x32|left}), as a block
 * on a line of its own, the way {@code {image:}} is. Neither takes an id; they differ only in whose face it is, which
 * the client decides. The server leaves both alone and only checks how they are written.
 * <p>
 * {@link PlayerHeadPlaceholders} and {@link NpcHeadPlaceholders} are the two {@link Kind}s; they extend this class so
 * {@code PlayerHeadPlaceholders.Ref} and {@code parse} stay reachable under their own name.
 */
public abstract class HeadPlaceholders {
    HeadPlaceholders() {}

    /** Whose face: the viewer's own, or the talking NPC's. */
    public enum Kind {
        PLAYER("player_head", "player heads"),
        NPC("npc_head", "NPC heads");

        /** The name written in braces. */
        public final String name;
        /** {@code {name}}: where a placeholder starts, arguments or not. */
        public final String opening;
        /** One placeholder; group 1 is its arguments (empty, or starting with {@code |}). */
        public final Pattern pattern;
        private final String plural;

        Kind(String name, String plural) {
            this.name = name;
            this.opening = "{" + name;
            this.pattern = Pattern.compile("\\{" + name + "((?:\\|[^|{}]*)*)}");
            this.plural = plural;
        }
    }

    /** A parsed placeholder: its written size and position, and whatever else was written after {@code |}. */
    public record Ref(Optional<PlaceholderArgs.Size> size, Optional<String> position, List<String> unknownArgs) {
        /** Written with a size or position: meant as a block on its own line. */
        public boolean block() { return size.isPresent() || position.isPresent(); }
    }

    /** The reference at a {@link Kind#pattern} matcher's current match. */
    public static Ref parse(Matcher m) {
        return parse(m.group(1));
    }

    /** @param args the text after the name: empty, or starting with {@code |}. A head has no count or light. */
    public static Ref parse(String args) {
        PlaceholderArgs a = PlaceholderArgs.parse(args, false);
        return new Ref(a.size(), a.position(), a.unknown());
    }

    /**
     * Validator messages for this kind's placeholders in the text, each distinct message once.
     *
     * @param surface where the text is shown: vanilla chat, action bar and title cannot draw heads at all, and
     *                one-line text draws them inline whatever size is written.
     */
    public static List<String> problems(Component text, PlaceholderArgs.Surface surface, Kind kind) {
        String s = text.getString();
        if (!s.contains(kind.opening)) return List.of();
        List<String> out = new ArrayList<>();
        Matcher m = kind.pattern.matcher(s);
        int matched = 0;
        while (m.find()) {
            matched++;
            String written = m.group();
            if (surface == PlaceholderArgs.Surface.CHAT) {
                add(out, written + ": chat, action bar and title messages cannot show " + kind.plural + " — it will show as written");
                continue;
            }
            Ref ref = parse(m);
            for (String a : ref.unknownArgs()) {
                add(out, written + ": unknown argument '" + a + "' — use 32x32 for a size, left/center/right/fit for a position");
            }
            String block = surface.blockProblem(written);
            if (ref.block() && block != null) add(out, block);
        }
        if (openings(s, kind) > matched) {
            add(out, "a {" + kind.name + "} placeholder is malformed (not closed with }, or a { inside it) — it will show as written");
        }
        return out;
    }

    /** How many times this kind starts in the text — not counting longer names like {@code {player_heads}}. */
    static int openings(String s, Kind kind) {
        String opening = kind.opening;
        int n = 0;
        for (int i = s.indexOf(opening); i >= 0; i = s.indexOf(opening, i + 1)) {
            int next = i + opening.length();
            if (next >= s.length() || !(Character.isLetterOrDigit(s.charAt(next)) || s.charAt(next) == '_')) n++;
        }
        return n;
    }

    private static void add(List<String> out, String message) {
        if (!out.contains(message)) out.add(message);
    }
}
