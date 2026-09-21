package net.ledok.npcsld.util;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.PlainTextContents;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Discord-flavoured Markdown for every authored text: {@code **bold**}, {@code *italic*}, {@code __underline__},
 * {@code ~~strikethrough~~}, {@code ||obfuscated||}, {@code ***bold italic***}; color spans {@code {#ff8800}text{/}};
 * size spans {@code {size:1.5}text{/}}; headings at the start of a line ({@code # }, {@code ## }, {@code ### }, subtext
 * {@code -# }); backslash escapes {@code \* \_ \~ \| \{ \# \\}. Single underscores are not italic, markers must touch
 * the text they wrap, unclosed markers and spans stay literal, and other {@code {placeholders}} are opaque tokens that
 * are never parsed inside. Legacy {@code §} codes are dropped, here and in the component objects {@link #CODEC} reads.
 * Sizes travel as {@link TextSize} carriers.
 * <p>
 * {@link #parse} never fails; {@link #serialize} writes the canonical Markdown of a component, or nothing when Markdown
 * can't express it (translations, click/hover events, fonts, foreign insertions), and {@link #CODEC} then falls back to
 * the vanilla JSON component. Server-safe: no client classes.
 */
public final class MarkdownText {
    private MarkdownText() {}

    /** Matched emphasis in one source string, for editing tools: the flag and the source ranges of the marker chars consumed for it. */
    public record Emphasis(Flag flag, int openStart, int openEnd, int closeStart, int closeEnd) {}

    public enum Flag { BOLD, ITALIC, UNDERLINE, STRIKETHROUGH, OBFUSCATED }

    /**
     * The characters a Markdown text shows, for editing tools: {@code chars.charAt(i)} comes from the source range
     * [{@code start[i]}, {@code end[i]}) (two chars for an escape) and has the emphasis {@code flags[i]}, a bit
     * {@code 1 << flag.ordinal()} per {@link Flag}. Newlines are included. Positions are in the text with {@code \r\n}
     * and {@code \r} normalized to {@code \n}. {@code token[i]} is the index of the first character of the opaque
     * {@code {placeholder}} character {@code i} belongs to ({@code i} itself outside one): editing tools keep a token whole.
     */
    public record Glyphs(String chars, int[] start, int[] end, int[] flags, int[] token) {
        public int length() { return chars.length(); }
    }

    /** A matched color ({@code value} = lowercase {@code rrggbb}) or size span ({@code value} = the canonical number) and its source ranges. */
    public record Span(boolean color, String value, int openStart, int openEnd, int closeStart, int closeEnd) {}

    static final Pattern COLOR = Pattern.compile("\\{#([0-9a-fA-F]{6})}");
    static final Pattern SIZE = Pattern.compile("\\{size:(\\d{1,4}(?:\\.\\d{1,4})?)}");
    static final Pattern CLOSE = Pattern.compile("\\{/}");
    static final Pattern OPAQUE = Pattern.compile("\\{[A-Za-z_][A-Za-z0-9_]*(?::[^|{}\\s]+)?(?:\\|[^|{}\\n]*)*}");
    private static final Pattern BAD_COLOR = Pattern.compile("\\{#[^}\\s]*}");
    private static final Pattern BAD_SIZE = Pattern.compile("\\{size:[^}]*}");

    private static final int B = 1, I = 2, U = 4, S = 8, O = 16;
    private static final String ESCAPABLE = "\\*_~|{#";

    // ------------------------------------------------------------------------------------------------ parsing

    /** Parse Markdown into a component. Never throws, never fails: whatever isn't markup is text. */
    public static Component parse(String markdown) {
        return new Parser(markdown).build();
    }

    /** The text with its formatting stripped: {@code parse(markdown).getString()}. */
    public static String plain(String markdown) {
        return parse(markdown).getString();
    }

    /** Every matched emphasis pair (positions in the text with {@code \r\n} and {@code \r} normalized to {@code \n}). */
    public static List<Emphasis> emphasis(String markdown) {
        return List.copyOf(new Parser(markdown).emphasis);
    }

    /** The shown characters with their source ranges and emphasis (see {@link Glyphs}). */
    public static Glyphs glyphs(String markdown) {
        return new Parser(markdown).glyphs();
    }

    /** Every matched color and size span, in the order they open. */
    public static List<Span> spans(String markdown) {
        return List.copyOf(new Parser(markdown).spans);
    }

    private static final byte T_TEXT = 0, T_ESC = 1, T_OPAQUE = 2, T_COLOR = 3, T_SIZE = 4, T_CLOSE = 5, T_DELIM = 6, T_NL = 7, T_STRIP = 8;
    private static final byte K_NORMAL = 0, K_ESC_BRACE = 1, K_NL = 2;

    private static final class Tok {
        final byte type;
        final int start, end;
        int rgb;
        String size;
        boolean matched;
        int cellStart, cellEnd;

        Tok(byte type, int start, int end) {
            this.type = type;
            this.start = start;
            this.end = end;
        }

        boolean isSpan() { return type == T_COLOR || type == T_SIZE || type == T_CLOSE; }
    }

    /** A delimiter run on the emphasis stack: its unconsumed marker cells are [lo, hi). */
    private static final class Delim {
        final Tok tok;
        final char ch;
        int lo, hi;

        Delim(Tok tok, char ch, int lo, int hi) {
            this.tok = tok;
            this.ch = ch;
            this.lo = lo;
            this.hi = hi;
        }
    }

    private static final class Parser {
        final String s;
        final int n;
        final List<Tok> toks = new ArrayList<>();
        final List<TextSize.Heading> headings = new ArrayList<>(); // per line, null = none
        final List<Emphasis> emphasis = new ArrayList<>();
        final List<Span> spans = new ArrayList<>();
        // cells
        char[] chars;
        int[] cellLine, cellRgb, cellSrc, cellSrcEnd, cellGroup;
        /** The first cell of the opaque token the next cells belong to; -1 outside one. */
        int groupStart = -1;
        String[] cellSize;
        byte[] cellKind;
        boolean[] consumed;
        int[][] flagDiff;
        int cells;

        Parser(String markdown) {
            String t = markdown.indexOf('\r') >= 0 ? markdown.replace("\r\n", "\n").replace('\r', '\n') : markdown;
            this.s = t;
            this.n = t.length();
            tokenize();
            matchSpans();
            assignCells();
            matchEmphasis();
        }

        private void tokenize() {
            Matcher color = COLOR.matcher(s), size = SIZE.matcher(s), close = CLOSE.matcher(s), opaque = OPAQUE.matcher(s);
            int i = heading(0);
            while (i < n) {
                char c = s.charAt(i);
                if (c == '\n') {
                    toks.add(new Tok(T_NL, i, i + 1));
                    i = heading(i + 1);
                } else if (c == '\\' && i + 1 < n && ESCAPABLE.indexOf(s.charAt(i + 1)) >= 0) {
                    toks.add(new Tok(T_ESC, i, i + 2));
                    i += 2;
                } else if (c == '{') {
                    if (looking(color, i)) {
                        Tok t = new Tok(T_COLOR, i, color.end());
                        t.rgb = Integer.parseInt(color.group(1), 16);
                        toks.add(t);
                        i = color.end();
                    } else if (looking(size, i)) {
                        Tok t = new Tok(T_SIZE, i, size.end());
                        t.size = TextSize.canonicalValue(size.group(1));
                        toks.add(t);
                        i = size.end();
                    } else if (looking(close, i)) {
                        toks.add(new Tok(T_CLOSE, i, close.end()));
                        i = close.end();
                    } else if (looking(opaque, i)) {
                        toks.add(new Tok(T_OPAQUE, i, opaque.end()));
                        i = opaque.end();
                    } else {
                        toks.add(new Tok(T_TEXT, i, i + 1));
                        i++;
                    }
                } else if (c == '*' || c == '_' || c == '~' || c == '|') {
                    int j = i;
                    while (j < n && s.charAt(j) == c) j++;
                    int len = j - i;
                    boolean delim = c == '*' ? len <= 3 : len == 2;
                    toks.add(new Tok(delim ? T_DELIM : T_TEXT, i, j));
                    i = j;
                } else if (c == '§') {
                    int j = sectionCodeEnd(s, i);
                    toks.add(new Tok(T_STRIP, i, j));
                    i = j;
                } else {
                    int j = i + 1;
                    while (j < n && !special(j)) j++;
                    toks.add(new Tok(T_TEXT, i, j));
                    i = j;
                }
            }
        }

        private boolean special(int j) {
            char c = s.charAt(j);
            return switch (c) {
                case '\n', '{', '*', '_', '~', '|', '§' -> true;
                case '\\' -> j + 1 < n && ESCAPABLE.indexOf(s.charAt(j + 1)) >= 0;
                default -> false;
            };
        }

        private boolean looking(Matcher m, int i) {
            m.region(i, n);
            return m.lookingAt();
        }

        /** Record the heading of the line starting at {@code i}; returns where its content starts. */
        private int heading(int i) {
            TextSize.Heading h = null;
            int skip = 0;
            if (s.startsWith("# ", i)) { h = TextSize.Heading.H1; skip = 2; }
            else if (s.startsWith("## ", i)) { h = TextSize.Heading.H2; skip = 3; }
            else if (s.startsWith("### ", i)) { h = TextSize.Heading.H3; skip = 4; }
            else if (s.startsWith("-# ", i)) { h = TextSize.Heading.SUB; skip = 3; }
            headings.add(h);
            return i + skip;
        }

        private void matchSpans() {
            List<Tok> stack = new ArrayList<>();
            for (Tok t : toks) {
                if (t.type == T_COLOR || t.type == T_SIZE) stack.add(t);
                else if (t.type == T_CLOSE && !stack.isEmpty()) {
                    Tok open = stack.remove(stack.size() - 1);
                    open.matched = true;
                    t.matched = true;
                    boolean color = open.type == T_COLOR;
                    spans.add(new Span(color, color ? String.format("%06x", open.rgb) : open.size,
                            open.start, open.end, t.start, t.end));
                }
            }
        }

        private void assignCells() {
            chars = new char[n];
            cellLine = new int[n];
            cellSrc = new int[n];
            cellSrcEnd = new int[n];
            cellGroup = new int[n];
            cellRgb = new int[n];
            cellSize = new String[n];
            cellKind = new byte[n];
            consumed = new boolean[n];
            List<Tok> open = new ArrayList<>();
            int line = 0;
            for (Tok t : toks) {
                t.cellStart = cells;
                if (t.type == T_STRIP) { // a § code shows nothing
                    t.cellEnd = cells;
                    continue;
                }
                if (t.matched) {
                    if (t.type == T_CLOSE) open.remove(open.size() - 1);
                    else open.add(t);
                    t.cellEnd = cells;
                    continue;
                }
                int rgb = -1;
                String size = null;
                for (int k = open.size() - 1; k >= 0 && (rgb < 0 || size == null); k--) {
                    Tok o = open.get(k);
                    if (o.type == T_COLOR && rgb < 0) rgb = o.rgb;
                    if (o.type == T_SIZE && size == null) size = o.size;
                }
                if (t.type == T_ESC) {
                    char c = s.charAt(t.start + 1);
                    cell(c, line, rgb, size, c == '{' ? K_ESC_BRACE : K_NORMAL, t.start, t.end);
                } else if (t.type == T_NL) {
                    cell('\n', line, -1, null, K_NL, t.start, t.end);
                    line++;
                } else {
                    groupStart = t.type == T_OPAQUE ? t.cellStart : -1;
                    for (int k = t.start; k < t.end; k++) cell(s.charAt(k), line, rgb, size, K_NORMAL, k, k + 1);
                    groupStart = -1;
                }
                t.cellEnd = cells;
            }
            flagDiff = new int[5][cells + 1];
        }

        private void cell(char c, int line, int rgb, @Nullable String size, byte kind, int src, int srcEnd) {
            chars[cells] = c;
            cellGroup[cells] = groupStart >= 0 ? groupStart : cells;
            cellSrc[cells] = src;
            cellSrcEnd[cells] = srcEnd;
            cellLine[cells] = line;
            cellRgb[cells] = rgb;
            cellSize[cells] = size;
            cellKind[cells] = kind;
            cells++;
        }

        /** The nearest content token index before/after {@code i} on its line, skipping matched spans; -1 if none. */
        private int[] neighbours(boolean before) {
            int[] out = new int[toks.size()];
            int last = -1;
            for (int k = 0; k < toks.size(); k++) {
                int idx = before ? k : toks.size() - 1 - k;
                Tok t = toks.get(idx);
                out[idx] = last;
                if (t.type == T_NL) last = -1;
                else if (!(t.isSpan() && t.matched) && t.type != T_STRIP) last = idx;
            }
            return out;
        }

        private char firstChar(Tok t) { return t.type == T_ESC ? s.charAt(t.start + 1) : s.charAt(t.start); }

        private char lastChar(Tok t) { return s.charAt(t.end - 1); }

        private void matchEmphasis() {
            int[] prev = neighbours(true), next = neighbours(false);
            List<Delim> stack = new ArrayList<>();
            for (int k = 0; k < toks.size(); k++) {
                Tok t = toks.get(k);
                if (t.type == T_NL) { stack.clear(); continue; }
                if (t.type != T_DELIM) continue;
                boolean canOpen = next[k] >= 0 && !Character.isWhitespace(firstChar(toks.get(next[k])));
                boolean canClose = prev[k] >= 0 && !Character.isWhitespace(lastChar(toks.get(prev[k])));
                char ch = s.charAt(t.start);
                int lo = t.cellStart, hi = t.cellEnd;
                if (canClose) {
                    while (lo < hi) {
                        int match = -1;
                        for (int j = stack.size() - 1; j >= 0; j--) {
                            Delim d = stack.get(j);
                            if (d.ch == ch && compatible(ch, d.hi - d.lo, hi - lo)) { match = j; break; }
                        }
                        if (match < 0) break;
                        Delim d = stack.get(match);
                        int take = Math.min(d.hi - d.lo, hi - lo);
                        if (!touches(d.hi, lo)) break; // the shown text between them starts or ends on a space
                        pair(ch, take, d, lo, t);
                        d.hi -= take;
                        lo += take;
                        while (stack.size() > match + 1) stack.remove(stack.size() - 1);
                        if (d.hi == d.lo) stack.remove(match);
                    }
                }
                if (lo < hi && canOpen) stack.add(new Delim(t, ch, lo, hi));
            }
        }

        /** Whether the unconsumed cells in [from, to) are empty or start and end on non-whitespace. */
        private boolean touches(int from, int to) {
            int a = from;
            while (a < to && consumed[a]) a++;
            if (a == to) return true;
            int b = to - 1;
            while (consumed[b]) b--;
            return !Character.isWhitespace(chars[a]) && !Character.isWhitespace(chars[b]);
        }

        private static boolean compatible(char ch, int a, int b) {
            if (ch != '*') return a == b;
            return a == b || (a == 3 && b < 3) || (b == 3 && a < 3);
        }

        /** {@code k} chars of an opener (from its inner side) pair with a closer's run starting at cell {@code closeLo}. */
        private void pair(char ch, int k, Delim opener, int closeLo, Tok closer) {
            int openHi = opener.hi;
            for (int c = openHi - k; c < openHi; c++) consumed[c] = true;
            for (int c = closeLo; c < closeLo + k; c++) consumed[c] = true;
            // Marker cells map straight to source positions: both runs are contiguous source chars.
            int openSrc = opener.tok.start + (openHi - opener.tok.cellStart), closeSrc = closer.start + (closeLo - closer.cellStart);
            if (ch == '*') {
                if (k == 3) {
                    flag(Flag.BOLD, openHi, closeLo);
                    flag(Flag.ITALIC, openHi, closeLo);
                    emphasis.add(new Emphasis(Flag.BOLD, openSrc - 3, openSrc - 1, closeSrc + 1, closeSrc + 3));
                    emphasis.add(new Emphasis(Flag.ITALIC, openSrc - 1, openSrc, closeSrc, closeSrc + 1));
                } else {
                    Flag f = k == 2 ? Flag.BOLD : Flag.ITALIC;
                    flag(f, openHi, closeLo);
                    emphasis.add(new Emphasis(f, openSrc - k, openSrc, closeSrc, closeSrc + k));
                }
            } else {
                Flag f = ch == '_' ? Flag.UNDERLINE : ch == '~' ? Flag.STRIKETHROUGH : Flag.OBFUSCATED;
                flag(f, openHi, closeLo);
                emphasis.add(new Emphasis(f, openSrc - k, openSrc, closeSrc, closeSrc + k));
            }
        }

        private void flag(Flag f, int from, int to) {
            if (from >= to) return;
            flagDiff[f.ordinal()][from]++;
            flagDiff[f.ordinal()][to]--;
        }

        Glyphs glyphs() {
            StringBuilder out = new StringBuilder();
            int[] start = new int[cells], end = new int[cells], flags = new int[cells], token = new int[cells];
            int[] depth = new int[5];
            int k = 0;
            for (int c = 0; c < cells; c++) {
                for (int f = 0; f < 5; f++) depth[f] += flagDiff[f][c];
                if (consumed[c]) continue;
                int fl = 0;
                if (cellKind[c] != K_NL) for (int f = 0; f < 5; f++) if (depth[f] > 0) fl |= 1 << f;
                out.append(chars[c]);
                start[k] = cellSrc[c];
                end[k] = cellSrcEnd[c];
                flags[k] = fl;
                token[k] = k - (c - cellGroup[c]); // opaque cells are never consumed: the token's cells are contiguous glyphs
                k++;
            }
            return new Glyphs(out.toString(), Arrays.copyOf(start, k), Arrays.copyOf(end, k), Arrays.copyOf(flags, k),
                    Arrays.copyOf(token, k));
        }

        Component build() {
            List<Component> runs = new ArrayList<>();
            StringBuilder run = new StringBuilder();
            Style runStyle = Style.EMPTY;
            long runKey = 0;
            String runSize = null;
            boolean runBreaks = false, haveStyle = false;
            int[] depth = new int[5];
            for (int c = 0; c < cells; c++) {
                for (int f = 0; f < 5; f++) depth[f] += flagDiff[f][c];
                if (consumed[c]) continue;
                long key;
                String size = null;
                TextSize.Heading heading = null;
                if (cellKind[c] == K_NL) {
                    key = 0; // a newline never carries any style
                } else {
                    int flags = 0;
                    for (int f = 0; f < 5; f++) if (depth[f] > 0) flags |= 1 << f;
                    heading = headings.get(cellLine[c]);
                    size = cellSize[c];
                    key = flags | ((long) (cellRgb[c] + 1) << 5) | ((long) (heading == null ? 0 : heading.ordinal() + 1) << 30);
                }
                // An escaped '{' is always a node of its own, so no placeholder pass can see "\{player}" as {player}.
                boolean breaks = cellKind[c] == K_ESC_BRACE;
                boolean sameStyle = haveStyle && key == runKey && Objects.equals(size, runSize);
                if (run.isEmpty() || !sameStyle || breaks || runBreaks) {
                    if (!run.isEmpty()) runs.add(Component.literal(run.toString()).setStyle(runStyle));
                    run.setLength(0);
                    if (!sameStyle) {
                        runStyle = style((int) (key & 31), cellKind[c] == K_NL ? -1 : cellRgb[c], heading, size);
                        runKey = key;
                        runSize = size;
                        haveStyle = true;
                    }
                }
                runBreaks = breaks;
                run.append(chars[c]);
            }
            if (!run.isEmpty()) runs.add(Component.literal(run.toString()).setStyle(runStyle));
            if (runs.isEmpty()) return Component.empty();
            if (runs.size() == 1 && runs.get(0).getStyle().isEmpty()) return runs.get(0);
            MutableComponent root = Component.empty();
            for (Component r : runs) root.append(r);
            return root;
        }
    }

    private static Style style(int flags, int rgb, @Nullable TextSize.Heading heading, @Nullable String size) {
        Style st = Style.EMPTY;
        if ((flags & B) != 0) st = st.withBold(true);
        if ((flags & I) != 0) st = st.withItalic(true);
        if ((flags & U) != 0) st = st.withUnderlined(true);
        if ((flags & S) != 0) st = st.withStrikethrough(true);
        if ((flags & O) != 0) st = st.withObfuscated(true);
        if (rgb >= 0) st = st.withColor(TextColor.fromRgb(rgb));
        if (heading != null || size != null) st = TextSize.with(st, new TextSize.Size(heading, size));
        return st;
    }

    // ------------------------------------------------------------------------------------------------ serializing

    /** A component flattened to per-char attributes. */
    private static final class Flat {
        final StringBuilder chars = new StringBuilder();
        int[] flags = new int[16], rgb = new int[16], seg = new int[16];
        TextSize.Size[] size = new TextSize.Size[16];
        int segments;

        void add(char c, int f, int color, @Nullable TextSize.Size sz) {
            int i = chars.length();
            if (i == flags.length) {
                flags = Arrays.copyOf(flags, i * 2);
                rgb = Arrays.copyOf(rgb, i * 2);
                seg = Arrays.copyOf(seg, i * 2);
                size = Arrays.copyOf(size, i * 2);
            }
            chars.append(c);
            flags[i] = f;
            rgb[i] = color;
            seg[i] = segments;
            size[i] = sz;
        }

        int length() { return chars.length(); }

        static Flat of(Component text) {
            Flat flat = new Flat();
            text.visit((style, str) -> {
                if (str.isEmpty()) return Optional.empty();
                int f = (style.isBold() ? B : 0) | (style.isItalic() ? I : 0) | (style.isUnderlined() ? U : 0)
                        | (style.isStrikethrough() ? S : 0) | (style.isObfuscated() ? O : 0);
                int color = style.getColor() != null ? style.getColor().getValue() & 0xFFFFFF : -1;
                TextSize.Size sz = TextSize.of(style).orElse(null);
                for (int k = 0; k < str.length(); k++) flat.add(str.charAt(k), f, color, sz);
                flat.segments++;
                return Optional.empty();
            }, Style.EMPTY);
            return flat;
        }

        /** No segment boundary inside [from, to). */
        boolean whole(int from, int to) { return seg[from] == seg[to - 1]; }
    }

    /**
     * The canonical Markdown for a component, or empty when Markdown can't express it: non-literal contents
     * (translations, keybinds…), click or hover events, a non-default font, an insertion that isn't a payload-free size
     * carrier, a heading on part of a line, or emphasis starting or ending on whitespace. The result is verified by
     * parsing it back, so a Markdown string never changes what a text shows.
     */
    public static Optional<String> serialize(Component text) {
        if (!expressible(text)) return Optional.empty();
        Flat flat = Flat.of(text);
        String out = emit(flat);
        if (out == null) return Optional.empty();
        if (!sameRendering(Flat.of(parse(out)), flat)) return Optional.empty();
        return Optional.of(out);
    }

    /** Plain text as Markdown that shows exactly that text. */
    public static String escape(String plain) {
        return serialize(Component.literal(plain)).orElseGet(() -> {
            StringBuilder sb = new StringBuilder(plain.length() + 8);
            for (int i = 0; i < plain.length(); i++) {
                char c = plain.charAt(i);
                if (ESCAPABLE.indexOf(c) >= 0) sb.append('\\');
                sb.append(c);
            }
            return sb.toString();
        });
    }

    private static boolean expressible(Component c) {
        if (!(c.getContents() instanceof PlainTextContents)) return false;
        Style st = c.getStyle();
        if (st.getClickEvent() != null || st.getHoverEvent() != null) return false;
        if (!Style.DEFAULT_FONT.equals(st.getFont())) return false;
        String insertion = st.getInsertion();
        if (insertion != null && (TextSize.of(st).isEmpty() || TextSize.payload(insertion) != null)) return false;
        for (Component sib : c.getSiblings()) if (!expressible(sib)) return false;
        return true;
    }

    private static final String[] MARKERS = { "**", "*", "__", "~~", "||" };

    /** One piece of an output line: a literal char (index into the flat text) or markup. */
    private record Piece(int index, @Nullable String markup, boolean verbatim, boolean escapeBrace) {
        static Piece markup(String m) { return new Piece(-1, m, false, false); }
    }

    private static @Nullable String emit(Flat f) {
        String text = f.chars.toString();
        StringBuilder out = new StringBuilder(text.length() + 16);
        int a = 0;
        int len = f.length();
        while (true) {
            int b = text.indexOf('\n', a);
            if (b < 0) b = len;
            String line = emitLine(f, text, a, b);
            if (line == null) return null;
            out.append(line);
            if (b >= len) break;
            out.append('\n');
            a = b + 1;
        }
        return out.toString();
    }

    private static @Nullable String emitLine(Flat f, String text, int a, int b) {
        if (a == b) return "";
        TextSize.Heading heading = f.size[a] != null ? f.size[a].heading() : null;
        for (int i = a; i < b; i++) {
            TextSize.Heading h = f.size[i] != null ? f.size[i].heading() : null;
            if (h != heading) return null;
        }
        // Emphasis intervals per flag: end index (exclusive) of the interval containing each flagged char.
        int[][] ends = new int[5][];
        for (int fl = 0; fl < 5; fl++) {
            int bit = 1 << fl;
            int[] e = new int[b - a];
            for (int i = b - 1; i >= a; i--) {
                if ((f.flags[i] & bit) == 0) continue;
                e[i - a] = i + 1 < b && (f.flags[i + 1] & bit) != 0 ? e[i + 1 - a] : i + 1;
            }
            for (int i = a; i < b; i++) {
                if ((f.flags[i] & bit) == 0) continue;
                boolean starts = i == a || (f.flags[i - 1] & bit) == 0;
                if (starts && (Character.isWhitespace(text.charAt(i)) || Character.isWhitespace(text.charAt(e[i - a] - 1)))) return null;
            }
            ends[fl] = e;
        }

        List<Piece> pieces = new ArrayList<>();
        List<Integer> open = new ArrayList<>(); // emphasis flags, in opening order
        int[] openEnd = new int[5];
        int openRgb = -1;
        String openSize = null;
        boolean colorOpen = false, sizeOpen = false;
        for (int p = a; p <= b; p++) {
            // 1. emphasis closers (reopening what was opened later but runs on)
            List<Integer> reopen = new ArrayList<>();
            int lowest = -1;
            for (int k = 0; k < open.size(); k++) if (openEnd[open.get(k)] == p) { lowest = k; break; }
            if (lowest >= 0) {
                for (int k = open.size() - 1; k >= lowest; k--) {
                    int fl = open.remove(k);
                    pieces.add(Piece.markup(MARKERS[fl]));
                    if (openEnd[fl] != p) reopen.add(0, fl);
                }
            }
            // 2./3. span closers and openers; a size span is always outside a color span
            String wantSize = null;
            int wantRgb = -1;
            if (p < b) {
                if (f.size[p] != null && f.size[p].value() != null) {
                    try { wantSize = TextSize.canonicalValue(f.size[p].value()); } catch (NumberFormatException e) { return null; }
                }
                wantRgb = f.rgb[p];
            }
            boolean sizeChanges = !Objects.equals(wantSize, sizeOpen ? openSize : null);
            boolean colorChanges = wantRgb != (colorOpen ? openRgb : -1);
            if (sizeChanges || colorChanges) {
                if (colorOpen) { pieces.add(Piece.markup("{/}")); colorOpen = false; }
                if (sizeChanges && sizeOpen) { pieces.add(Piece.markup("{/}")); sizeOpen = false; }
                if (sizeChanges && wantSize != null) { pieces.add(Piece.markup("{size:" + wantSize + "}")); sizeOpen = true; openSize = wantSize; }
                if (wantRgb >= 0) { pieces.add(Piece.markup("{#" + hex(wantRgb) + "}")); colorOpen = true; openRgb = wantRgb; }
            }
            if (p == b) break;
            // 4. emphasis openers: longest interval first, ties in B I U S O order
            List<Integer> openers = new ArrayList<>(reopen);
            for (int fl = 0; fl < 5; fl++) {
                if ((f.flags[p] & (1 << fl)) != 0 && !open.contains(fl) && !openers.contains(fl)) {
                    openers.add(fl);
                    openEnd[fl] = ends[fl][p - a];
                }
            }
            openers.sort((x, y) -> openEnd[x] != openEnd[y] ? Integer.compare(openEnd[y], openEnd[x]) : Integer.compare(x, y));
            for (int fl : openers) {
                pieces.add(Piece.markup(MARKERS[fl]));
                open.add(fl);
            }
            // the char, and a whole opaque placeholder written verbatim
            // A {placeholder} inside one node is written verbatim (nothing escaped inside); one split across nodes (by
            // markup, or an escaped brace) starts with \{ so no placeholder pass can take it whole.
            char c = text.charAt(p);
            boolean escapeBrace = false;
            if (c == '{' && !looking(COLOR, text, p) && !looking(SIZE, text, p) && !looking(CLOSE, text, p)) {
                Matcher m = OPAQUE.matcher(text);
                m.region(p, text.length());
                if (m.lookingAt()) {
                    if (f.whole(p, m.end())) {
                        for (int q = p; q < m.end(); q++) pieces.add(new Piece(q, null, true, false));
                        p = m.end() - 1;
                        continue;
                    }
                    escapeBrace = true;
                }
            }
            pieces.add(new Piece(p, null, false, escapeBrace));
        }
        return write(pieces, text, heading);
    }

    private static boolean looking(Pattern pattern, String text, int at) {
        Matcher m = pattern.matcher(text);
        m.region(at, text.length());
        return m.lookingAt();
    }

    private static String write(List<Piece> pieces, String text, @Nullable TextSize.Heading heading) {
        // The output before brace escapes, with the offset of each piece.
        StringBuilder raw = new StringBuilder();
        int[] at = new int[pieces.size()];
        for (int k = 0; k < pieces.size(); k++) {
            Piece pc = pieces.get(k);
            at[k] = raw.length();
            if (pc.markup() != null) raw.append(pc.markup());
            else raw.append(text.charAt(pc.index()));
        }
        String rawText = raw.toString();
        StringBuilder out = new StringBuilder(rawText.length() + 8);
        if (heading != null) out.append(heading.marker()).append(' ');
        int contentStart = out.length();
        for (int k = 0; k < pieces.size(); k++) {
            Piece pc = pieces.get(k);
            if (pc.markup() != null) { out.append(pc.markup()); continue; }
            char c = text.charAt(pc.index());
            if (!pc.verbatim()) {
                int pos = at[k];
                switch (c) {
                    case '\\', '*' -> out.append('\\');
                    case '_', '~', '|' -> {
                        boolean prevSame = pos > 0 && rawText.charAt(pos - 1) == c;
                        boolean nextSame = pos + 1 < rawText.length() && rawText.charAt(pos + 1) == c;
                        if (prevSame || nextSame) out.append('\\');
                    }
                    case '{' -> {
                        if (pc.escapeBrace() || looking(COLOR, rawText, pos) || looking(SIZE, rawText, pos) || looking(CLOSE, rawText, pos)
                                || looking(OPAQUE, rawText, pos)) out.append('\\');
                    }
                    default -> {}
                }
            }
            out.append(c);
        }
        if (heading == null) {
            // A literal line that would read as a heading: escape its '#'.
            String line = out.substring(contentStart);
            if (line.startsWith("# ") || line.startsWith("## ") || line.startsWith("### ")) out.insert(contentStart, '\\');
            else if (line.startsWith("-# ")) out.insert(contentStart + 1, '\\');
        }
        return out.toString();
    }

    private static String hex(int rgb) {
        String h = Integer.toHexString(rgb & 0xFFFFFF);
        return "000000".substring(h.length()) + h;
    }

    /**
     * The same per-char look: char, emphasis flags, color and size (heading and canonical value), ignoring newlines'
     * attributes; plus, for a {@code {placeholder}}, whether it lies inside one node (which decides whether a placeholder
     * pass fills it).
     */
    static boolean sameRendering(Component x, Component y) {
        return sameRendering(Flat.of(x), Flat.of(y));
    }

    private static boolean sameRendering(Flat x, Flat y) {
        if (x.length() != y.length()) return false;
        String text = x.chars.toString();
        if (!text.contentEquals(y.chars)) return false;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') continue;
            if (x.flags[i] != y.flags[i] || x.rgb[i] != y.rgb[i] || !sameSize(x.size[i], y.size[i])) return false;
        }
        int i = text.indexOf('{');
        if (i >= 0) {
            Matcher m = OPAQUE.matcher(text);
            for (; i >= 0; i = text.indexOf('{', i + 1)) {
                m.region(i, text.length());
                if (m.lookingAt() && !looking(SIZE, text, i) && x.whole(i, m.end()) != y.whole(i, m.end())) return false;
            }
        }
        return true;
    }

    private static boolean sameSize(@Nullable TextSize.Size x, @Nullable TextSize.Size y) {
        if (x == null || y == null) return x == y;
        if (x.heading() != y.heading()) return false;
        if (x.value() == null || y.value() == null) return x.value() == y.value();
        return canonicalOrRaw(x.value()).equals(canonicalOrRaw(y.value()));
    }

    private static String canonicalOrRaw(String value) {
        try { return TextSize.canonicalValue(value); } catch (NumberFormatException e) { return value; }
    }

    // ------------------------------------------------------------------------------------------------ codec

    /**
     * Authored text: a JSON (or NBT) string is Markdown; anything else is a vanilla text component. Encodes the
     * canonical Markdown when it can express the text, else the vanilla component — never a bare string (which would
     * read back as Markdown), so a plain fallback is wrapped as {@code {"text": …}}. Inside a component object,
     * strings are plain text (vanilla decodes them).
     */
    public static final Codec<Component> CODEC = new Codec<>() {
        @Override
        public <T> DataResult<Pair<Component, T>> decode(DynamicOps<T> ops, T input) {
            DataResult<String> str = ops.getStringValue(input);
            if (str.result().isPresent()) return DataResult.success(Pair.of(MarkdownText.parse(str.result().get()), ops.empty()));
            return ComponentSerialization.CODEC.decode(ops, input).map(p -> p.mapFirst(MarkdownText::stripSectionCodes));
        }

        @Override
        public <T> DataResult<T> encode(Component input, DynamicOps<T> ops, T prefix) {
            Optional<String> md = serialize(input);
            if (md.isPresent()) return ops.mergeToPrimitive(prefix, ops.createString(md.get()));
            return ComponentSerialization.CODEC.encode(input, ops, ops.empty()).flatMap(t -> {
                Optional<String> bare = ops.getStringValue(t).result();
                T value = bare.isPresent() ? ops.createMap(Map.of(ops.createString("text"), ops.createString(bare.get()))) : t;
                return prefix.equals(ops.empty()) ? DataResult.success(value) : ops.mergeToPrimitive(prefix, value);
            });
        }

        @Override
        public String toString() { return "MarkdownText"; }
    };

    // ------------------------------------------------------------------------------------------------ § codes

    /**
     * The end of the legacy {@code §} code at {@code i}: the {@code §} and the character after it, which vanilla would
     * read as its format — or just the {@code §} before a newline or at the end, so a line break is never swallowed.
     */
    private static int sectionCodeEnd(String s, int i) {
        if (i + 1 >= s.length() || s.charAt(i + 1) == '\n') return i + 1;
        return i + 1 + Character.charCount(s.codePointAt(i + 1));
    }

    private static String stripSection(String s) {
        if (s.indexOf('§') < 0) return s;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); ) {
            if (s.charAt(i) == '§') { i = sectionCodeEnd(s, i); continue; }
            sb.append(s.charAt(i++));
        }
        return sb.toString();
    }

    /** A vanilla component with the {@code §} codes removed from its literal strings; the same instance when it has none. */
    static Component stripSectionCodes(Component c) {
        boolean changed = false;
        List<Component> siblings = new ArrayList<>(c.getSiblings().size());
        for (Component sib : c.getSiblings()) {
            Component stripped = stripSectionCodes(sib);
            changed |= stripped != sib;
            siblings.add(stripped);
        }
        net.minecraft.network.chat.ComponentContents contents = c.getContents();
        if (contents instanceof PlainTextContents lit) {
            String text = stripSection(lit.text());
            if (!text.equals(lit.text())) {
                contents = PlainTextContents.create(text);
                changed = true;
            }
        }
        if (!changed) return c;
        MutableComponent out = MutableComponent.create(contents).setStyle(c.getStyle());
        siblings.forEach(out::append);
        return out;
    }

    // ------------------------------------------------------------------------------------------------ validator

    /** Validator messages for Markdown mistakes and sizes that don't apply on {@code surface}, each distinct message once. */
    public static List<String> problems(Component text, PlaceholderArgs.Surface surface) {
        List<String> out = new ArrayList<>();
        try {
            String s = text.getString();
            for (int i = s.indexOf('{'); i >= 0; i = s.indexOf('{', i + 1)) {
                Matcher m;
                if ((m = at(COLOR, s, i)) != null) add(out, m.group() + ": this color span is never closed with {/} — it shows as written");
                else if ((m = at(SIZE, s, i)) != null) add(out, m.group() + ": this size span is never closed with {/} — it shows as written");
                else if (at(CLOSE, s, i) != null) add(out, "a {/} closes nothing (no {#color} or {size:} span is open) — it shows as written");
                else if ((m = at(BAD_COLOR, s, i)) != null) add(out, m.group() + ": a color needs 6 hex digits, like {#ff8800} — it shows as written");
                else if ((m = at(BAD_SIZE, s, i)) != null) add(out, m.group() + ": a size is a plain number from 0.5 to 4, like {size:1.5} — it shows as written");
            }
            String sizeProblem = surface.sizeProblem();
            text.visit((style, str) -> {
                if (str.isEmpty()) return Optional.empty();
                Optional<TextSize.Size> size = TextSize.of(style);
                if (size.isEmpty()) return Optional.empty();
                TextSize.Size sz = size.get();
                if (sz.value() != null && sz.outOfRange()) {
                    add(out, "{size:" + sz.value() + "}: sizes go from 0.5 to 4 — it is drawn at " + (sz.scale() >= TextSize.MAX ? "4" : "0.5"));
                }
                if (sizeProblem != null) add(out, sizeProblem);
                return Optional.empty();
            }, Style.EMPTY);
        } catch (RuntimeException e) {
            add(out, "this text could not be checked: " + e);
        }
        return out;
    }

    private static @Nullable Matcher at(Pattern pattern, String s, int i) {
        Matcher m = pattern.matcher(s);
        m.region(i, s.length());
        return m.lookingAt() ? m : null;
    }

    private static void add(List<String> out, String message) {
        if (!out.contains(message)) out.add(message);
    }
}
