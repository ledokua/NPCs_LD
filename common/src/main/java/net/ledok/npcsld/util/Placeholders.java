package net.ledok.npcsld.util;

import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text placeholders resolved on the server when a line is presented or a command runs:
 * {@code {player}} (name), {@code {player_uuid}}, {@code {npc}} (display name), {@code {x}} {@code {y}} {@code {z}}
 * (player block position).
 * <p>
 * {@code {t:some.lang.key}} splices in a translatable component: the key resolves on each player's own
 * client, so two players in one conversation read the same line in their own languages. Ship the keys in a
 * resource pack's lang files. In command strings (which cannot carry components) the key resolves
 * server-side instead, in the server's language.
 */
public final class Placeholders {
    private Placeholders() {}

    private static final Pattern LANG_KEY = Pattern.compile("\\{t:([A-Za-z0-9_.\\-]+)}");

    public static String apply(String s, ServerPlayer player, @Nullable Entity npc) {
        if (s.indexOf('{') < 0) return s;
        // Lang keys first, then the plain placeholders — so a translation value may itself say "{npc}".
        // A plain string cannot defer to the client: the server-side npc_lang tables (in the player's own
        // client language) answer first, then the server's built-in language. &-codes are stripped.
        s = LANG_KEY.matcher(s).replaceAll(m -> Matcher.quoteReplacement(
                LegacyText.toComponent(net.ledok.npcsld.dialog.ServerLang.get().lookup(player, m.group(1))
                        .orElseGet(() -> Language.getInstance().getOrDefault(m.group(1)))).getString()));
        return applyPlain(s, player, npc);
    }

    /** Replace placeholders inside literal parts of a component (styles and translation keys are kept). */
    public static Component apply(Component c, ServerPlayer player, @Nullable Entity npc) {
        if (!containsBrace(c)) return c;
        MutableComponent out;
        if (c.getContents() instanceof PlainTextContents.LiteralContents lit) {
            out = withLangKeys(applyPlain(lit.text(), player, npc), c.getStyle(), player, npc);
        } else {
            out = c.plainCopy().withStyle(c.getStyle());
        }
        for (Component sib : c.getSiblings()) out.append(apply(sib, player, npc));
        return out;
    }

    /** The string replacements minus the server-side lang resolution — components splice a translatable instead. */
    private static String applyPlain(String s, ServerPlayer player, @Nullable Entity npc) {
        if (s.indexOf('{') < 0) return s;
        return s.replace("{player}", player.getGameProfile().getName())
                .replace("{player_uuid}", player.getStringUUID())
                .replace("{npc}", npc != null ? npc.getDisplayName().getString() : "")
                .replace("{npc_uuid}", npc != null ? npc.getStringUUID() : "")
                .replace("{x}", String.valueOf(player.blockPosition().getX()))
                .replace("{y}", String.valueOf(player.blockPosition().getY()))
                .replace("{z}", String.valueOf(player.blockPosition().getZ()));
    }

    /**
     * Split {@code {t:key}} markers out of a literal run, keeping the style. A key the server's npc_lang
     * tables know (in this player's client language) is baked in — the value goes through the plain
     * placeholders again (a translation may say "Hi, I am {npc}") and through {@code &}-codes, so
     * translators keep the full toolbox. An unknown key becomes a translatable component for the client's
     * own resource packs to resolve (placeholders inside those cannot be server-filled — prefer npc_lang).
     */
    private static MutableComponent withLangKeys(String s, Style style, ServerPlayer player, @Nullable Entity npc) {
        Matcher m = LANG_KEY.matcher(s);
        if (!m.find()) return Component.literal(s).withStyle(style);
        MutableComponent out = Component.empty().withStyle(style); // children inherit the run's style
        int last = 0;
        do {
            if (m.start() > last) out.append(Component.literal(s.substring(last, m.start())));
            String key = m.group(1);
            out.append(net.ledok.npcsld.dialog.ServerLang.get().lookup(player, key)
                    .<Component>map(value -> LegacyText.toComponent(applyPlain(value, player, npc)))
                    .orElseGet(() -> Component.translatable(key)));
            last = m.end();
        } while (m.find());
        if (last < s.length()) out.append(Component.literal(s.substring(last)));
        return out;
    }

    private static boolean containsBrace(Component c) {
        if (c.getContents() instanceof PlainTextContents.LiteralContents lit && lit.text().indexOf('{') >= 0) return true;
        for (Component sib : c.getSiblings()) if (containsBrace(sib)) return true;
        return false;
    }
}
