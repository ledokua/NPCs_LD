package net.ledok.npcsld.util;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The arguments after the id in {@code {item:}} and {@code {image:}}, split on {@code |} and recognized by shape in
 * any order: {@code x12} a count, {@code 64x64} a size, {@code left}/{@code center}/{@code right}/{@code fit} a
 * position, {@code light0}–{@code light15} how brightly an item drawn in the world is lit. Anything else — a count or
 * a light where none is understood included — is kept as unknown for the validator to name.
 */
public record PlaceholderArgs(int count, Optional<Size> size, Optional<String> position, OptionalInt light,
                              List<String> unknown) {
    public record Size(int width, int height) {}

    /** Where a text is shown, which decides what a size, position or light does there. */
    public enum Surface {
        /** Wrapped dialog text (a line's body, a speech bubble): a sized placeholder gets a line of its own. */
        BLOCKS,
        /** One-line dialog text (options, speaker names, progress labels): everything stays inline. */
        LINE,
        /** Vanilla chat, action bar and title. */
        CHAT;

        /** The validator's note on a size or position written here, or null where they work. */
        public @Nullable String blockProblem(String written) {
            return switch (this) {
                case BLOCKS -> null;
                case LINE -> written + ": sizes and positions only apply in dialog lines and speech bubbles — here it is drawn inline at line height";
                case CHAT -> written + ": sizes and positions have no effect in chat, action bar and title messages";
            };
        }

        /** The validator's note on a Markdown heading, subtext or {@code {size:}} span here, or null where sizes apply. */
        public @Nullable String sizeProblem() {
            return switch (this) {
                case BLOCKS -> null;
                case LINE -> "headings, subtext and {size:} only apply in dialog lines and speech bubbles — here the text is drawn at normal size and color";
                case CHAT -> "headings, subtext and {size:} have no effect in chat, action bar and title messages — the text is drawn at normal size and color";
            };
        }

        /** The validator's note on a light level written here, or null where it works. */
        public @Nullable String lightProblem(String written) {
            return this == CHAT ? written + ": a light level has no effect in chat, action bar and title messages" : null;
        }
    }

    public static final List<String> POSITIONS = List.of("left", "center", "right", "fit");
    /** The brightest light level, as in the world: an item lit at 15 looks like its HUD icon. */
    public static final int MAX_LIGHT = 15;

    private static final Pattern COUNT = Pattern.compile("x(\\d{1,4})");
    private static final Pattern SIZE = Pattern.compile("(\\d{1,4})x(\\d{1,4})");
    private static final Pattern LIGHT = Pattern.compile("light(\\d{1,2})");

    /** {@link #parse(String, boolean, boolean)} where no light level is understood. */
    public static PlaceholderArgs parse(String args, boolean counts) {
        return parse(args, counts, false);
    }

    /**
     * @param args   the text after the id: empty, or starting with {@code |}.
     * @param counts whether {@code x12} is a count here; where it is not, it is an unknown argument.
     * @param lights whether {@code light0}–{@code light15} is a light level here; where it is not, likewise.
     */
    public static PlaceholderArgs parse(String args, boolean counts, boolean lights) {
        int count = 1;
        Size size = null;
        String position = null;
        int light = -1;
        List<String> unknown = new ArrayList<>();
        if (!args.isEmpty()) {
            for (String part : args.substring(1).split("\\|", -1)) {
                String a = part.trim().toLowerCase(Locale.ROOT);
                Matcher c = COUNT.matcher(a), s = SIZE.matcher(a), l = LIGHT.matcher(a);
                if (counts && c.matches()) count = Math.max(1, Integer.parseInt(c.group(1)));
                else if (s.matches()) size = new Size(Math.max(1, Integer.parseInt(s.group(1))), Math.max(1, Integer.parseInt(s.group(2))));
                else if (POSITIONS.contains(a)) position = a;
                else if (lights && l.matches() && Integer.parseInt(l.group(1)) <= MAX_LIGHT) light = Integer.parseInt(l.group(1));
                else unknown.add(part);
            }
        }
        return new PlaceholderArgs(count, Optional.ofNullable(size), Optional.ofNullable(position),
                light < 0 ? OptionalInt.empty() : OptionalInt.of(light), List.copyOf(unknown));
    }

    /** Written with a size or position: meant as a block on its own line. */
    public boolean block() { return size.isPresent() || position.isPresent(); }
}
