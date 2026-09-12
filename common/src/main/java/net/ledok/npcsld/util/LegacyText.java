package net.ledok.npcsld.util;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.PlainTextContents;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Conversion between "{@code &}-code" text ({@code &6gold &lbold &r}, {@code &#RRGGBB}, newlines) and chat
 * components. Authors type the legacy form; graphs store proper components so translation keys and JSON authoring
 * keep working.
 */
public final class LegacyText {
    private LegacyText() {}

    /** Parse {@code &}/{@code §} codes into a styled component. */
    public static Component toComponent(String legacy) {
        MutableComponent out = Component.empty();
        Style style = Style.EMPTY;
        StringBuilder run = new StringBuilder();
        int i = 0, n = legacy.length();
        while (i < n) {
            char c = legacy.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < n) {
                char code = Character.toLowerCase(legacy.charAt(i + 1));
                if (code == '#' && i + 7 < n + 0 && isHex(legacy, i + 2, 6)) {
                    flush(out, run, style);
                    style = style.withColor(TextColor.fromRgb(Integer.parseInt(legacy.substring(i + 2, i + 8), 16)));
                    i += 8;
                    continue;
                }
                ChatFormatting f = ChatFormatting.getByCode(code);
                if (f != null) {
                    flush(out, run, style);
                    style = switch (f) {
                        case RESET -> Style.EMPTY;
                        case BOLD -> style.withBold(true);
                        case ITALIC -> style.withItalic(true);
                        case UNDERLINE -> style.withUnderlined(true);
                        case STRIKETHROUGH -> style.withStrikethrough(true);
                        case OBFUSCATED -> style.withObfuscated(true);
                        default -> style.withColor(f); // colors: keep formats, replace color
                    };
                    i += 2;
                    continue;
                }
            }
            run.append(c);
            i++;
        }
        flush(out, run, style);
        // A single unstyled run collapses to a plain literal.
        if (out.getSiblings().size() == 1 && out.getSiblings().get(0).getStyle().isEmpty()) return out.getSiblings().get(0);
        if (out.getSiblings().isEmpty()) return Component.literal("");
        return out;
    }

    private static boolean isHex(String s, int from, int len) {
        if (from + len > s.length()) return false;
        for (int i = from; i < from + len; i++) if (Character.digit(s.charAt(i), 16) < 0) return false;
        return true;
    }

    private static void flush(MutableComponent out, StringBuilder run, Style style) {
        if (run.isEmpty()) return;
        out.append(Component.literal(run.toString()).withStyle(style));
        run.setLength(0);
    }

    /**
     * Render a component as {@code &}-codes. Empty when the component uses anything but literal text (translation
     * keys, click events…), which the legacy form cannot express.
     */
    public static Optional<String> toLegacy(Component component) {
        if (!literalOnly(component)) return Optional.empty();
        List<String[]> segments = new ArrayList<>(); // {codes, text}
        StringBuilder sb = new StringBuilder();
        Style[] prev = { Style.EMPTY };
        component.visit((style, str) -> {
            if (str.isEmpty()) return Optional.empty();
            sb.append(codesFor(prev[0], style));
            sb.append(str);
            prev[0] = style;
            return Optional.empty();
        }, Style.EMPTY);
        return Optional.of(sb.toString());
    }

    private static boolean literalOnly(Component c) {
        if (!(c.getContents() instanceof PlainTextContents)) return false;
        Style s = c.getStyle();
        if (s.getClickEvent() != null || s.getHoverEvent() != null || s.getInsertion() != null || s.getFont() != Style.DEFAULT_FONT) return false;
        for (Component sib : c.getSiblings()) if (!literalOnly(sib)) return false;
        return true;
    }

    /** Codes needed to go from {@code from} to {@code to}: additions only, or a reset when something was removed. */
    private static String codesFor(Style from, Style to) {
        boolean removed = (from.isBold() && !to.isBold()) || (from.isItalic() && !to.isItalic())
                || (from.isUnderlined() && !to.isUnderlined()) || (from.isStrikethrough() && !to.isStrikethrough())
                || (from.isObfuscated() && !to.isObfuscated()) || (from.getColor() != null && to.getColor() == null);
        StringBuilder sb = new StringBuilder();
        Style base = from;
        if (removed) { sb.append("&r"); base = Style.EMPTY; }
        if (to.getColor() != null && !to.getColor().equals(base.getColor())) sb.append(colorCode(to.getColor()));
        if (to.isBold() && !base.isBold()) sb.append("&l");
        if (to.isItalic() && !base.isItalic()) sb.append("&o");
        if (to.isUnderlined() && !base.isUnderlined()) sb.append("&n");
        if (to.isStrikethrough() && !base.isStrikethrough()) sb.append("&m");
        if (to.isObfuscated() && !base.isObfuscated()) sb.append("&k");
        return sb.toString();
    }

    private static String colorCode(TextColor color) {
        for (ChatFormatting f : ChatFormatting.values()) {
            if (f.isColor() && f.getColor() != null && f.getColor() == color.getValue()) return "&" + f.getChar();
        }
        return String.format("&#%06X", color.getValue());
    }
}
