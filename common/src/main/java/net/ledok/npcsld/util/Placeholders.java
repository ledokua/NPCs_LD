package net.ledok.npcsld.util;

import net.ledok.vectorlib.text.TextSize;
import net.ledok.vectorlib.text.MarkdownText;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text placeholders resolved on the server when a line is presented or a command runs:
 * {@code {player}} (name), {@code {player_uuid}}, {@code {npc}} (display name), {@code {x}} {@code {y}} {@code {z}}
 * (player block position).
 * <p>
 * {@code {t:some.lang.key}} splices in a translation, a Markdown value ({@link MarkdownText}), so one key can hold a
 * whole styled line. A key the server's npc_lang tables know is baked in, in the player's own client language; any
 * other key is sent as a marker ({@link #langMarker}) that the client resolves in its own language from its resource
 * packs, as Markdown too. In command strings (which cannot carry components) the key resolves server-side instead,
 * in the server's language, with its formatting stripped.
 * <p>
 * Every pass works per literal node, so an escaped brace ({@code \{player}}, its own node) is never filled.
 * <p>
 * The editor previews the same replacements on the client with {@link #preview}; the placeholders it offers
 * are listed in {@link PlaceholderCatalog}.
 */
public final class Placeholders {
    private Placeholders() {}

    private static final Pattern LANG_KEY = Pattern.compile("\\{t:([A-Za-z0-9_.\\-]+)}");

    /**
     * Placeholders in a plain string (a command). {@code {t:}} values come from the npc_lang tables, then the server's
     * built-in language; their formatting is stripped.
     */
    public static String apply(String s, ServerPlayer player, @Nullable Entity npc) {
        if (s.indexOf('{') < 0) return s;
        // Lang keys first, then the plain placeholders — so a translation value may itself say "{npc}".
        s = LANG_KEY.matcher(s).replaceAll(m -> Matcher.quoteReplacement(MarkdownText.plain(
                net.ledok.npcsld.dialog.ServerLang.get().lookup(player, m.group(1))
                        .orElseGet(() -> Language.getInstance().getOrDefault(m.group(1))))));
        return applyPlain(s, player, npcName(npc), npcUuid(npc));
    }

    /** Replace placeholders inside literal parts of a component (styles and translation keys are kept). */
    public static Component apply(Component c, ServerPlayer player, @Nullable Entity npc) {
        if (!containsBrace(c)) return c;
        String name = npcName(npc), uuid = npcUuid(npc);
        return resolve(c, s -> applyPlain(s, player, name, uuid), key -> net.ledok.npcsld.dialog.ServerLang.get().lookupText(player, key));
    }

    /**
     * The editor's preview on the client: the same replacements for this client's own player and the NPC
     * being edited (a stand-in without one). {@code lang} answers {@code {t:}} keys the way the server's
     * npc_lang tables would (the editor fetches them, parsed); keys it does not know become markers for the client's
     * resource packs.
     */
    public static Component preview(Component c, Player player, @Nullable Entity npc, Function<String, Optional<Component>> lang) {
        if (!containsBrace(c)) return c;
        String name = npc != null ? npcName(npc) : "NPC", uuid = npc != null ? npcUuid(npc) : new UUID(0, 0).toString();
        return resolve(c, s -> applyPlain(s, player, name, uuid), lang);
    }

    /**
     * The player-free core of {@link #apply(Component, ServerPlayer, Entity)}: {@code {t:}} keys split out of every
     * literal node and answered by {@code lang} (parsed Markdown, spliced with {@link TextSize#splice} so sizes merge),
     * else a {@link #langMarker}; then {@code plain} fills the other placeholders per literal node — in the line and in
     * the spliced values, after parsing, so a filled-in name is never read as Markdown. Values get no nested {@code {t:}}.
     */
    public static Component resolve(Component c, UnaryOperator<String> plain, Function<String, Optional<Component>> lang) {
        if (!containsBrace(c)) return c;
        return resolve(c, Style.EMPTY, plain, lang);
    }

    private static Component resolve(Component c, Style parent, UnaryOperator<String> plain,
                                     Function<String, Optional<Component>> lang) {
        if (!containsBrace(c)) return c;
        Style effective = c.getStyle().applyTo(parent);
        MutableComponent out = c.getContents() instanceof PlainTextContents.LiteralContents lit
                ? withLangKeys(lit.text(), c.getStyle(), effective, plain, lang)
                : c.plainCopy().setStyle(c.getStyle());
        for (Component sib : c.getSiblings()) out.append(resolve(sib, effective, plain, lang));
        return out;
    }

    /**
     * A {@code {t:key}} the server doesn't know: vanilla shows the client's translation, or {@code {t:key}} as written
     * when no side knows it. The exact fallback marks the {@code {t:}} origin, so the client parses its translation as
     * Markdown ({@code ClientLangText}) and never touches other translatables.
     */
    public static MutableComponent langMarker(String key) {
        return Component.translatableWithFallback(key, "{t:" + key + "}");
    }

    /** Whether a translatable is a {@link #langMarker}: the fallback is exactly {@code {t:key}} and it has no arguments. */
    public static boolean isLangMarker(TranslatableContents t) {
        String fallback = t.getFallback();
        return t.getArgs().length == 0 && fallback != null && fallback.length() == t.getKey().length() + 4
                && fallback.startsWith("{t:") && fallback.endsWith("}") && fallback.regionMatches(3, t.getKey(), 0, t.getKey().length());
    }

    private static String npcName(@Nullable Entity npc) { return npc != null ? npc.getDisplayName().getString() : ""; }

    private static String npcUuid(@Nullable Entity npc) { return npc != null ? npc.getStringUUID() : ""; }

    /** The string replacements minus the lang resolution. */
    private static String applyPlain(String s, Player player, String npcName, String npcUuid) {
        if (s.indexOf('{') < 0) return s;
        return s.replace("{player}", player.getGameProfile().getName())
                .replace("{player_uuid}", player.getStringUUID())
                .replace("{npc}", npcName)
                .replace("{npc_uuid}", npcUuid)
                .replace("{x}", String.valueOf(player.blockPosition().getX()))
                .replace("{y}", String.valueOf(player.blockPosition().getY()))
                .replace("{z}", String.valueOf(player.blockPosition().getZ()));
    }

    /** Split {@code {t:key}} markers out of a literal run, keeping the style; children inherit it. */
    private static MutableComponent withLangKeys(String s, Style style, Style effective, UnaryOperator<String> plain,
                                                 Function<String, Optional<Component>> lang) {
        Matcher m = LANG_KEY.matcher(s);
        if (!m.find()) return Component.literal(plain.apply(s)).setStyle(style);
        MutableComponent out = Component.empty().setStyle(style);
        int last = 0;
        do {
            if (m.start() > last) out.append(Component.literal(plain.apply(s.substring(last, m.start()))));
            String key = m.group(1);
            out.append(lang.apply(key)
                    .map(value -> TextSize.splice(fillPlain(value, plain), effective))
                    .orElseGet(() -> langMarker(key)));
            last = m.end();
        } while (m.find());
        if (last < s.length()) out.append(Component.literal(plain.apply(s.substring(last))));
        return out;
    }

    /** A copy with the plain placeholders filled in each literal node; styles, other contents and node boundaries kept. */
    private static Component fillPlain(Component c, UnaryOperator<String> plain) {
        if (!containsBrace(c)) return c;
        MutableComponent out = c.getContents() instanceof PlainTextContents.LiteralContents lit
                ? Component.literal(plain.apply(lit.text()))
                : c.plainCopy();
        out.setStyle(c.getStyle());
        for (Component sib : c.getSiblings()) out.append(fillPlain(sib, plain));
        return out;
    }

    private static boolean containsBrace(Component c) {
        if (c.getContents() instanceof PlainTextContents.LiteralContents lit && lit.text().indexOf('{') >= 0) return true;
        for (Component sib : c.getSiblings()) if (containsBrace(sib)) return true;
        return false;
    }
}
