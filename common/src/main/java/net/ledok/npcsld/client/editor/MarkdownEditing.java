package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.util.MarkdownText;
import net.ledok.npcsld.util.TextSize;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * The text editor's toolbar edits on Markdown source, as pure functions: toggling emphasis, color and size spans,
 * headings. Each returns the whole new text and the selection to put back (on the edited text, never on markers).
 * Emphasis state is read from the parser ({@link MarkdownText#emphasis}, {@link MarkdownText#glyphs}), never by
 * counting marker characters, and every emphasis edit is checked by parsing it back: when a hand edit can't give
 * exactly the intended styles, the text is rewritten in canonical Markdown ({@link MarkdownText#serialize}) instead.
 */
public final class MarkdownEditing {
    private MarkdownEditing() {}

    /** A new text and its selection. */
    public record Edit(String text, int selStart, int selEnd) {}

    public static String marker(MarkdownText.Flag flag) {
        return switch (flag) {
            case BOLD -> "**";
            case ITALIC -> "*";
            case UNDERLINE -> "__";
            case STRIKETHROUGH -> "~~";
            case OBFUSCATED -> "||";
        };
    }

    // ---------------------------------------------------------------- emphasis

    /**
     * Toggle bold, italic, underline, strikethrough or obfuscated on the selection. With nothing selected, a caret
     * between an empty marker pair removes the pair, else an empty pair is inserted with the caret inside. A selection
     * over several lines is styled line by line (markers never pair across lines), each part trimmed of spaces. When
     * every part already has the style it is removed from the selection only (the rest of a longer run keeps it);
     * otherwise it is added, merging with runs of that style it overlaps or touches.
     */
    public static Edit toggle(String text, int selStart, int selEnd, MarkdownText.Flag flag) {
        int s = Math.max(0, Math.min(Math.min(selStart, selEnd), text.length()));
        int e = Math.max(0, Math.min(Math.max(selStart, selEnd), text.length()));
        String m = marker(flag);
        if (s == e) return caretToggle(text, s, m);

        MarkdownText.Glyphs g = MarkdownText.glyphs(text);
        int k0 = contentAt(g, s), k1 = contentAt(g, e);
        // A {placeholder} is styled whole: markers inside one would break it.
        if (k0 < g.length()) k0 = g.token()[k0];
        while (k1 < g.length() && g.token()[k1] != k1) k1++;
        List<int[]> parts = new ArrayList<>();
        int from = k0;
        for (int k = k0; k <= k1; k++) {
            if (k == k1 || g.chars().charAt(k) == '\n') {
                int[] t = trim(g, from, k);
                if (t != null) parts.add(t);
                from = k + 1;
            }
        }
        if (parts.isEmpty()) return new Edit(text, s, e);

        int bit = 1 << flag.ordinal();
        List<MarkdownText.Emphasis> em = of(MarkdownText.emphasis(text), flag);
        boolean on = true;
        for (int[] p : parts) on &= covering(em, g.start()[p[0]], g.end()[p[1] - 1]) != null;
        int[] intended = g.flags().clone();
        for (int[] p : parts) {
            for (int k = p[0]; k < p[1]; k++) intended[k] = on ? intended[k] & ~bit : intended[k] | bit;
        }

        String cur = text;
        for (int i = parts.size() - 1; i >= 0 && cur != null; i--) {
            int[] p = parts.get(i);
            MarkdownText.Glyphs cg = MarkdownText.glyphs(cur);
            if (!cg.chars().equals(g.chars())) { cur = null; break; } // an edit changed what shows: rewrite instead
            List<MarkdownText.Emphasis> cem = of(MarkdownText.emphasis(cur), flag);
            int ss = cg.start()[p[0]], ee = cg.end()[p[1] - 1];
            cur = on ? remove(cur, cg, cem, ss, ee, m) : add(cur, cem, ss, ee, m);
        }
        if (cur == null || !shows(MarkdownText.glyphs(cur), g, intended)) cur = rewrite(text, g, intended);
        if (cur == null) return new Edit(text, s, e);
        MarkdownText.Glyphs ng = MarkdownText.glyphs(cur);
        if (!ng.chars().equals(g.chars())) return new Edit(text, s, e);
        return new Edit(cur, ng.start()[parts.get(0)[0]], ng.end()[parts.get(parts.size() - 1)[1] - 1]);
    }

    private static Edit caretToggle(String text, int c, String m) {
        int l = m.length();
        char ch = m.charAt(0);
        if (c >= l && c + l <= text.length() && text.startsWith(m, c - l) && text.startsWith(m, c)
                && (c - l - 1 < 0 || text.charAt(c - l - 1) != ch) && (c + l >= text.length() || text.charAt(c + l) != ch)) {
            return new Edit(text.substring(0, c - l) + text.substring(c + l), c - l, c - l);
        }
        return new Edit(text.substring(0, c) + m + m + text.substring(c), c + l, c + l);
    }

    /** How many shown characters start before source position {@code pos}. */
    private static int contentAt(MarkdownText.Glyphs g, int pos) {
        int k = 0;
        while (k < g.length() && g.start()[k] < pos) k++;
        return k;
    }

    /** [from, to) without whitespace at either end; null when nothing is left. */
    private static int @Nullable [] trim(MarkdownText.Glyphs g, int from, int to) {
        while (from < to && Character.isWhitespace(g.chars().charAt(from))) from++;
        while (to > from && Character.isWhitespace(g.chars().charAt(to - 1))) to--;
        return from < to ? new int[] { from, to } : null;
    }

    private static List<MarkdownText.Emphasis> of(List<MarkdownText.Emphasis> all, MarkdownText.Flag flag) {
        return all.stream().filter(x -> x.flag() == flag).toList();
    }

    private static MarkdownText.@Nullable Emphasis covering(List<MarkdownText.Emphasis> em, int ss, int ee) {
        for (MarkdownText.Emphasis x : em) if (x.openEnd() <= ss && ee <= x.closeStart()) return x;
        return null;
    }

    /** Take the style off [ss, ee): drop the covering run's markers and wrap what is left of it on either side. */
    private static @Nullable String remove(String cur, MarkdownText.Glyphs g, List<MarkdownText.Emphasis> em, int ss, int ee, String m) {
        MarkdownText.Emphasis x = covering(em, ss, ee);
        if (x == null) return null;
        return cur.substring(0, x.openStart()) + rewrap(cur, g, x.openEnd(), ss, m) + cur.substring(ss, ee)
                + rewrap(cur, g, ee, x.closeStart(), m) + cur.substring(x.closeEnd());
    }

    /** Source [from, to) wrapped in {@code m} around its shown non-space characters; as it is when there are none. */
    private static String rewrap(String cur, MarkdownText.Glyphs g, int from, int to, String m) {
        int first = -1, last = -1;
        for (int k = 0; k < g.length(); k++) {
            if (g.start()[k] < from || g.end()[k] > to || Character.isWhitespace(g.chars().charAt(k))) continue;
            if (first < 0) first = k;
            last = k;
        }
        if (first < 0) return cur.substring(from, to);
        int a = g.start()[first], b = g.end()[last];
        return cur.substring(from, a) + m + cur.substring(a, b) + m + cur.substring(b, to);
    }

    /** Put the style on [ss, ee), merging with the runs of that style it overlaps or touches. */
    private static String add(String cur, List<MarkdownText.Emphasis> em, int ss, int ee, String m) {
        int u0 = ss, u1 = ee;
        List<int[]> drop = new ArrayList<>();
        for (MarkdownText.Emphasis x : em) {
            boolean involved = (x.openEnd() < ee && ss < x.closeStart()) || x.closeEnd() == ss || x.openStart() == ee;
            if (!involved) continue;
            u0 = Math.min(u0, x.openStart());
            u1 = Math.max(u1, x.closeEnd());
            drop.add(new int[] { x.openStart(), x.openEnd() });
            drop.add(new int[] { x.closeStart(), x.closeEnd() });
        }
        drop.sort(Comparator.comparingInt(r -> r[0]));
        StringBuilder mid = new StringBuilder();
        int at = u0;
        for (int[] r : drop) {
            if (r[0] > at) mid.append(cur, at, r[0]);
            at = Math.max(at, r[1]);
        }
        if (at < u1) mid.append(cur, at, u1);
        return cur.substring(0, u0) + m + mid + m + cur.substring(u1);
    }

    /** Whether the text shows the characters and placeholders of {@code was} with {@code flags} (whitespace may differ in style). */
    private static boolean shows(MarkdownText.Glyphs g, MarkdownText.Glyphs was, int[] flags) {
        String chars = was.chars();
        if (!g.chars().equals(chars) || !java.util.Arrays.equals(g.token(), was.token())) return false;
        for (int k = 0; k < flags.length; k++) {
            if (!Character.isWhitespace(chars.charAt(k)) && g.flags()[k] != flags[k]) return false;
        }
        return true;
    }

    /** The text with these emphasis flags, in canonical Markdown; null when it can't be written. */
    private static @Nullable String rewrite(String text, MarkdownText.Glyphs g, int[] intended) {
        int[] flags = intended.clone();
        String chars = g.chars();
        // Markdown can't style a run that starts or ends on a space: give those spaces up.
        for (int bit = 0; bit < 5; bit++) {
            int mask = 1 << bit;
            int k = 0;
            while (k < flags.length) {
                if ((flags[k] & mask) == 0 || chars.charAt(k) == '\n') { k++; continue; }
                int j = k;
                while (j < flags.length && (flags[j] & mask) != 0 && chars.charAt(j) != '\n') j++;
                int a = k, b = j;
                while (a < b && Character.isWhitespace(chars.charAt(a))) flags[a++] &= ~mask;
                while (b > a && Character.isWhitespace(chars.charAt(b - 1))) flags[--b] &= ~mask;
                k = j;
            }
        }
        Component parsed = MarkdownText.parse(text);
        MutableComponent root = Component.empty();
        int[] index = { 0 };
        parsed.visit((style, str) -> {
            int base = index[0];
            int i = 0;
            while (i < str.length()) {
                int f = base + i < flags.length ? flags[base + i] : 0;
                int j = i + 1;
                while (j < str.length() && base + j < flags.length && flags[base + j] == f) j++;
                root.append(Component.literal(str.substring(i, j)).setStyle(withFlags(style, f)));
                i = j;
            }
            index[0] += str.length();
            return Optional.empty();
        }, Style.EMPTY);
        if (index[0] != chars.length()) return null;
        return MarkdownText.serialize(root).orElse(null);
    }

    private static Style withFlags(Style style, int f) {
        return style.withBold((f & 1) != 0 ? Boolean.TRUE : null).withItalic((f & 2) != 0 ? Boolean.TRUE : null)
                .withUnderlined((f & 4) != 0 ? Boolean.TRUE : null).withStrikethrough((f & 8) != 0 ? Boolean.TRUE : null)
                .withObfuscated((f & 16) != 0 ? Boolean.TRUE : null);
    }

    // ---------------------------------------------------------------- color and size spans

    /** The color or size span exactly around the selection: the selection is the span, or what is inside it. */
    private static MarkdownText.@Nullable Span wrapped(String text, int s, int e, boolean color) {
        MarkdownText.Span best = null;
        for (MarkdownText.Span sp : MarkdownText.spans(text)) {
            if (sp.color() != color) continue;
            if ((sp.openStart() == s && sp.closeEnd() == e) || (sp.openEnd() == s && sp.closeStart() == e)) best = sp;
        }
        return best;
    }

    /** The color ({@code 0xRRGGBB}) of the span exactly around the selection, if any. */
    public static OptionalInt colorAt(String text, int s, int e) {
        MarkdownText.Span sp = wrapped(text, Math.min(s, e), Math.max(s, e), true);
        return sp == null ? OptionalInt.empty() : OptionalInt.of(Integer.parseInt(sp.value(), 16));
    }

    /** The value of the size span exactly around the selection, if any. */
    public static OptionalDouble sizeAt(String text, int s, int e) {
        MarkdownText.Span sp = wrapped(text, Math.min(s, e), Math.max(s, e), false);
        return sp == null ? OptionalDouble.empty() : OptionalDouble.of(Double.parseDouble(sp.value()));
    }

    /**
     * Color the selection: a span already exactly around it gets the new color; an empty selection gets an empty
     * span with the caret inside; otherwise the selection is wrapped (spans don't need to touch text, so nothing is
     * trimmed, but a heading marker at the start of the selection stays outside).
     */
    public static Edit color(String text, int s, int e, int rgb) {
        return span(text, s, e, true, "{#" + String.format("%06x", rgb & 0xFFFFFF) + "}");
    }

    /** {@link #color} for a size span; {@code value} is written canonically ({@code 1.50} → {@code 1.5}). */
    public static Edit size(String text, int s, int e, double value) {
        String v = TextSize.canonicalValue(new java.math.BigDecimal(value).setScale(4, java.math.RoundingMode.HALF_UP).toPlainString());
        return span(text, s, e, false, "{size:" + v + "}");
    }

    /** Remove the color span exactly around the selection; null when there is none. */
    public static @Nullable Edit uncolor(String text, int s, int e) {
        return unwrap(text, Math.min(s, e), Math.max(s, e), true);
    }

    /** Remove the size span exactly around the selection; null when there is none. */
    public static @Nullable Edit unsize(String text, int s, int e) {
        return unwrap(text, Math.min(s, e), Math.max(s, e), false);
    }

    private static Edit span(String text, int selStart, int selEnd, boolean color, String open) {
        int s = Math.min(selStart, selEnd), e = Math.max(selStart, selEnd);
        MarkdownText.Span sp = wrapped(text, s, e, color);
        if (sp != null) {
            int delta = open.length() - (sp.openEnd() - sp.openStart());
            String next = text.substring(0, sp.openStart()) + open + text.substring(sp.openEnd());
            return new Edit(next, sp.openEnd() + delta, sp.closeStart() + delta);
        }
        if (s == e) {
            return new Edit(text.substring(0, s) + open + "{/}" + text.substring(s), s + open.length(), s + open.length());
        }
        // Never split an escape or a {placeholder}: an end inside one moves outside it.
        MarkdownText.Glyphs g = MarkdownText.glyphs(text);
        for (int k = 0; k < g.length(); k++) {
            int group = g.token()[k];
            if ((g.start()[k] < s && s < g.end()[k]) || (s == g.start()[k] && group != k)) s = g.start()[group];
            if ((g.start()[k] < e && e < g.end()[k]) || (e == g.start()[k] && group != k)) {
                int last = k;
                while (last + 1 < g.length() && g.token()[last + 1] == group) last++;
                e = g.end()[last];
            }
        }
        int lineStart = text.lastIndexOf('\n', s - 1) + 1;
        int marker = headingMarkerLength(text, lineStart);
        if (marker > 0 && s < lineStart + marker) s = Math.min(e, lineStart + marker);
        String next = text.substring(0, s) + open + text.substring(s, e) + "{/}" + text.substring(e);
        return new Edit(next, s + open.length(), e + open.length());
    }

    private static @Nullable Edit unwrap(String text, int s, int e, boolean color) {
        MarkdownText.Span sp = wrapped(text, s, e, color);
        if (sp == null) return null;
        int openLen = sp.openEnd() - sp.openStart();
        String next = text.substring(0, sp.openStart()) + text.substring(sp.openEnd(), sp.closeStart()) + text.substring(sp.closeEnd());
        return new Edit(next, sp.openEnd() - openLen, sp.closeStart() - openLen);
    }

    // ---------------------------------------------------------------- headings

    /** The heading the line starting at {@code lineStart} has, or null. */
    public static TextSize.@Nullable Heading headingAt(String text, int lineStart) {
        if (text.startsWith("# ", lineStart)) return TextSize.Heading.H1;
        if (text.startsWith("## ", lineStart)) return TextSize.Heading.H2;
        if (text.startsWith("### ", lineStart)) return TextSize.Heading.H3;
        if (text.startsWith("-# ", lineStart)) return TextSize.Heading.SUB;
        return null;
    }

    private static int headingMarkerLength(String text, int lineStart) {
        TextSize.Heading h = headingAt(text, lineStart);
        return h == null ? 0 : h.marker().length() + 1;
    }

    /**
     * Make every line the selection touches (or the caret's line) a heading of {@code kind}, or plain text for
     * {@code null}. Existing heading markers are replaced; when all touched lines already are {@code kind}, they are
     * made plain (a toggle). Blank lines of a longer selection are left alone. The selection moves with the text.
     */
    public static Edit heading(String text, int selStart, int selEnd, TextSize.@Nullable Heading kind) {
        int s = Math.max(0, Math.min(Math.min(selStart, selEnd), text.length()));
        int e = Math.max(0, Math.min(Math.max(selStart, selEnd), text.length()));
        int last = e > s && text.charAt(e - 1) == '\n' ? e - 1 : e;
        List<Integer> starts = new ArrayList<>();
        int ls = text.lastIndexOf('\n', s - 1) + 1;
        while (true) {
            starts.add(ls);
            int nl = text.indexOf('\n', ls);
            if (nl < 0 || nl >= last) break;
            ls = nl + 1;
        }
        boolean multi = starts.size() > 1;
        boolean all = kind != null;
        for (int st : starts) {
            if (multi && blank(text, st)) continue;
            all &= headingAt(text, st) == kind;
        }
        // Edits as (position, removed length, inserted text), in order.
        List<Object[]> edits = new ArrayList<>();
        for (int st : starts) {
            if (multi && blank(text, st)) continue;
            int removed = headingMarkerLength(text, st);
            String inserted = kind != null && !all ? kind.marker() + " " : "";
            if (removed > 0 || !inserted.isEmpty()) edits.add(new Object[] { st, removed, inserted });
        }
        StringBuilder out = new StringBuilder();
        int at = 0;
        for (Object[] ed : edits) {
            int pos = (int) ed[0];
            out.append(text, at, pos).append((String) ed[2]);
            at = pos + (int) ed[1];
        }
        out.append(text.substring(at));
        return new Edit(out.toString(), map(edits, s), map(edits, e));
    }

    private static boolean blank(String text, int lineStart) {
        int nl = text.indexOf('\n', lineStart);
        return text.substring(lineStart, nl < 0 ? text.length() : nl).isBlank();
    }

    private static int map(List<Object[]> edits, int p) {
        int delta = 0;
        for (Object[] ed : edits) {
            int pos = (int) ed[0], removed = (int) ed[1], inserted = ((String) ed[2]).length();
            if (p < pos) break;
            if (p < pos + removed || p == pos) return pos + delta + inserted;
            delta += inserted - removed;
        }
        return p + delta;
    }
}
