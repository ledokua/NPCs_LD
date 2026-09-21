package net.ledok.npcsld.util;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * The size of a run of text — a Markdown heading ({@code # }, {@code ## }, {@code ### }, {@code -# }) and/or an inline
 * {@code {size:1.5}} span — carried in the run's {@link Style#getInsertion() insertion}:
 * {@code npcs_ld:size|<heading>|<value>[;<payload>]}. Vanilla ignores insertions when drawing and measuring, so a
 * carrier survives placeholders, splitting, the network and slicing, and vanilla surfaces simply show normal-size text.
 * The optional {@code ;payload} keeps another consumer's own insertion on a sized glyph (inline icons).
 * <p>
 * Server-safe: no client classes.
 */
public final class TextSize {
    private TextSize() {}

    public static final String PREFIX = "npcs_ld:size|";
    /** The size range {@code {size:}} values are drawn within; values outside it are kept, clamped when drawn and reported. */
    public static final float MIN = 0.5f, MAX = 4f;

    /** A Markdown heading: its marker, the scale it draws at and its id in the carrier. */
    public enum Heading {
        H1("#", 2f, "h1"), H2("##", 1.5f, "h2"), H3("###", 1.25f, "h3"), SUB("-#", 0.75f, "sub");

        private final String marker;
        private final float scale;
        private final String id;

        Heading(String marker, float scale, String id) {
            this.marker = marker;
            this.scale = scale;
            this.id = id;
        }

        /** {@code #}, {@code ##}, {@code ###} or {@code -#} (written followed by one space). */
        public String marker() { return marker; }
        public float scale() { return scale; }
        /** {@code h1}, {@code h2}, {@code h3} or {@code sub}. */
        public String id() { return id; }

        static @Nullable Heading byId(String id) {
            for (Heading h : values()) if (h.id.equals(id)) return h;
            return null;
        }
    }

    /**
     * @param heading the line's heading, or null
     * @param value   the innermost {@code {size:}} span's value as written (canonical), or null; not clamped
     */
    public record Size(@Nullable Heading heading, @Nullable String value) {
        public Size {
            if (heading == null && value == null) throw new IllegalArgumentException("a size needs a heading or a value");
        }

        /** The span value clamped to [{@link #MIN}, {@link #MAX}] when present (the innermost explicit size wins), else the heading's scale. */
        public float scale() {
            if (value != null) {
                float v = parsed(value);
                return Float.isNaN(v) ? 1f : Math.max(MIN, Math.min(MAX, v));
            }
            return heading.scale();
        }

        /** Subtext ({@code -#}): drawn in a muted color. Belongs to the heading, so a size span inside it stays muted. */
        public boolean muted() { return heading == Heading.SUB; }

        /** A span value outside [{@link #MIN}, {@link #MAX}]: kept as written, clamped when drawn. */
        public boolean outOfRange() {
            if (value == null) return false;
            float v = parsed(value);
            return Float.isNaN(v) || v < MIN || v > MAX;
        }

        /** The carrier string, without a payload. */
        public String carrier() {
            return PREFIX + (heading != null ? heading.id() : "") + "|" + (value != null ? value : "");
        }

        private static float parsed(String value) {
            try { return Float.parseFloat(value); } catch (NumberFormatException e) { return Float.NaN; }
        }
    }

    private static final ConcurrentHashMap<String, Optional<Size>> CACHE = new ConcurrentHashMap<>();

    /** The size a style carries, if any. Parses are cached, so a per-glyph lookup is a hash hit. */
    public static Optional<Size> of(Style style) {
        return of(style.getInsertion());
    }

    static Optional<Size> of(@Nullable String insertion) {
        if (insertion == null || !insertion.startsWith(PREFIX)) return Optional.empty();
        return CACHE.computeIfAbsent(insertion, TextSize::parse);
    }

    private static Optional<Size> parse(String insertion) {
        int semi = insertion.indexOf(';');
        String carrier = semi < 0 ? insertion : insertion.substring(0, semi);
        String rest = carrier.substring(PREFIX.length());
        int bar = rest.indexOf('|');
        if (bar < 0) return Optional.empty();
        String h = rest.substring(0, bar), v = rest.substring(bar + 1);
        Heading heading = h.isEmpty() ? null : Heading.byId(h);
        if (!h.isEmpty() && heading == null) return Optional.empty();
        if (!v.isEmpty()) {
            try { new BigDecimal(v); } catch (NumberFormatException e) { return Optional.empty(); }
        }
        if (heading == null && v.isEmpty()) return Optional.empty();
        return Optional.of(new Size(heading, v.isEmpty() ? null : v));
    }

    /** Set ({@code size} non-null) or clear the carrier on a style, keeping any payload. */
    public static Style with(Style style, @Nullable Size size) {
        String payload = payload(style.getInsertion());
        if (size == null) return style.withInsertion(payload);
        return style.withInsertion(payload == null ? size.carrier() : size.carrier() + ";" + payload);
    }

    /** The style's carrier (if any) followed by {@code ;payload}; just the payload without a carrier. */
    public static Style withPayload(Style style, String payload) {
        Optional<Size> size = of(style);
        return style.withInsertion(size.isPresent() ? size.get().carrier() + ";" + payload : payload);
    }

    /** The insertion minus the carrier: the payload after a carrier, a foreign insertion as it is, null if nothing is left. */
    public static @Nullable String payload(@Nullable String insertion) {
        if (insertion == null || !insertion.startsWith(PREFIX)) return insertion;
        if (of(insertion).isEmpty()) return insertion; // not a well-formed carrier: someone else's insertion
        int semi = insertion.indexOf(';');
        return semi < 0 ? null : insertion.substring(semi + 1);
    }

    /** Whether any run of the text carries a size. */
    public static boolean any(Component text) {
        if (of(text.getStyle()).isPresent()) return true;
        if (text.getContents() instanceof TranslatableContents t) {
            for (Object arg : t.getArgs()) if (arg instanceof Component c && any(c)) return true;
        }
        for (Component sib : text.getSiblings()) if (any(sib)) return true;
        return false;
    }

    /**
     * Drop every carrier (payloads kept) — for one-line and vanilla surfaces, which draw normal-size text. Structural,
     * never a flatten: contents (a translatable's key, fallback and arguments) and siblings stay as they are, so a
     * {@code {t:}} marker still resolves on the client. A text without carriers is returned as the same instance.
     */
    public static Component strip(Component text) {
        return rewrite(text, style -> {
            Optional<Size> size = of(style);
            return size.isPresent() ? style.withInsertion(payload(style.getInsertion())) : style;
        });
    }

    /** Heading and value: the child's, else the parent's. */
    public static @Nullable Size merge(@Nullable Size parent, @Nullable Size child) {
        if (parent == null) return child;
        if (child == null) return parent;
        return new Size(child.heading() != null ? child.heading() : parent.heading(),
                child.value() != null ? child.value() : parent.value());
    }

    /**
     * Prepare a translation value for splicing under a run styled {@code parent} (its effective style): value runs with
     * their own carrier get {@link #merge merge(parent, own)}, so {@code -# {t:x}} with a value holding {@code {size:2}}
     * stays muted; runs without one simply inherit the parent's through {@link Style#applyTo}.
     */
    public static Component splice(Component value, Style parent) {
        Optional<Size> outer = of(parent);
        if (outer.isEmpty()) return value;
        return rewrite(value, style -> {
            Optional<Size> own = of(style);
            return own.isPresent() ? with(style, merge(outer.get(), own.get())) : style;
        });
    }

    /** A canonical decimal: {@code 1.50} → {@code 1.5}, {@code 2.0} → {@code 2}. */
    public static String canonicalValue(String written) {
        return new BigDecimal(written).stripTrailingZeros().toPlainString();
    }

    /** Rebuild only the nodes whose subtree has a style the operator changes; others stay the same instance. */
    private static Component rewrite(Component text, UnaryOperator<Style> op) {
        Style style = op.apply(text.getStyle());
        ComponentContents contents = text.getContents();
        if (contents instanceof TranslatableContents t && t.getArgs().length > 0) {
            Object[] args = t.getArgs();
            Object[] next = null;
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof Component c) {
                    Component r = rewrite(c, op);
                    if (r != c) {
                        if (next == null) next = args.clone();
                        next[i] = r;
                    }
                }
            }
            if (next != null) contents = new TranslatableContents(t.getKey(), t.getFallback(), next);
        }
        List<Component> siblings = text.getSiblings();
        List<Component> nextSiblings = null;
        for (int i = 0; i < siblings.size(); i++) {
            Component s = siblings.get(i);
            Component r = rewrite(s, op);
            if (r != s) {
                if (nextSiblings == null) nextSiblings = new ArrayList<>(siblings);
                nextSiblings.set(i, r);
            }
        }
        if (style.equals(text.getStyle()) && contents == text.getContents() && nextSiblings == null) return text;
        MutableComponent out = MutableComponent.create(contents).setStyle(style);
        for (Component s : nextSiblings != null ? nextSiblings : siblings) out.append(s);
        return out;
    }
}
