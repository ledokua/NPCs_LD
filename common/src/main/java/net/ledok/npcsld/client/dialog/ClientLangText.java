package net.ledok.npcsld.client.dialog;

import net.ledok.vectorlib.text.MarkdownText;
import net.ledok.npcsld.util.Placeholders;
import net.ledok.vectorlib.text.TextSize;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The client half of {@code {t:}}: a key the server's npc_lang tables didn't know arrives as a marker
 * ({@link Placeholders#langMarker}), and this client answers it from its own translations (resource packs, mod lang
 * files), parsed as Markdown like a server value — or shows {@code {t:key}} as written when it doesn't know the key
 * either. Only markers are touched: vanilla translatables (item names, {@code npcs_ld.dialog.continue}) never are.
 * The parsed runs inherit the surrounding style, and sizes merge the way {@link TextSize#splice} describes.
 * <p>
 * Plain placeholders ({@code {player}}) inside a client-only translation stay as written: the server never saw it.
 */
public final class ClientLangText {
    private ClientLangText() {}

    /** Parsed translations per key, for {@link #source}; dropped when a resource reload swaps the language. */
    private static final Map<String, Component> CACHE = new ConcurrentHashMap<>();
    private static volatile @Nullable Language source;

    /** The text with every {@code {t:}} marker resolved; the same instance when it has none. */
    public static Component resolve(Component text) {
        if (!hasMarker(text)) return text;
        return resolve(text, Style.EMPTY);
    }

    private static Component resolve(Component c, Style parent) {
        if (!hasMarker(c)) return c;
        Style effective = c.getStyle().applyTo(parent);
        MutableComponent out;
        if (c.getContents() instanceof TranslatableContents t && Placeholders.isLangMarker(t)) {
            out = Component.empty().setStyle(c.getStyle());
            out.append(TextSize.splice(translation(t.getKey()), effective));
        } else if (c.getContents() instanceof TranslatableContents t) {
            Object[] args = t.getArgs().clone();
            for (int i = 0; i < args.length; i++) if (args[i] instanceof Component arg) args[i] = resolve(arg, Style.EMPTY);
            out = MutableComponent.create(new TranslatableContents(t.getKey(), t.getFallback(), args)).setStyle(c.getStyle());
        } else {
            out = c.plainCopy().setStyle(c.getStyle());
        }
        for (Component sib : c.getSiblings()) out.append(resolve(sib, effective));
        return out;
    }

    private static boolean hasMarker(Component c) {
        if (c.getContents() instanceof TranslatableContents t) {
            if (Placeholders.isLangMarker(t)) return true;
            for (Object arg : t.getArgs()) if (arg instanceof Component a && hasMarker(a)) return true;
        }
        for (Component sib : c.getSiblings()) if (hasMarker(sib)) return true;
        return false;
    }

    /** This client's translation of {@code key} as Markdown, parsed once per language; {@code {t:key}} when unknown. */
    static Component translation(String key) {
        Language lang = Language.getInstance();
        if (lang != source) {
            CACHE.clear();
            source = lang;
        }
        return CACHE.computeIfAbsent(key, k -> lang.has(k) ? MarkdownText.parse(lang.getOrDefault(k)) : Component.literal("{t:" + k + "}"));
    }
}
