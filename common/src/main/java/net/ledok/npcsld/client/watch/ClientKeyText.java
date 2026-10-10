package net.ledok.npcsld.client.watch;

import net.ledok.npcsld.network.DialogPayloads;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Client-side {@code {key:key.inventory}} placeholder: renders as the key that mapping is actually bound
 * to on this client ("E", "Right Button", …), so "press {key:key.inventory}" stays correct for remapped
 * keys. Resolved at display time, unlike the server-side {@code {player}} placeholders — the server cannot
 * know a client's bindings. An unknown mapping name is left as written, so typos stay visible.
 * <p>
 * This is the client's whole display-time pass: {@link #apply(Component)} first resolves the {@code {t:}} keys the
 * server didn't know from this client's translations ({@link net.ledok.npcsld.client.dialog.ClientLangText}), drops
 * text sizes in one-line text, and turns {@code {item:}} placeholders into inline icons
 * ({@link net.ledok.npcsld.client.dialog.InlineIcons}).
 */
public final class ClientKeyText {
    private static final Pattern KEY = Pattern.compile("\\{key:([A-Za-z0-9_.\\-]+)}");

    private ClientKeyText() {}

    /**
     * Apply to everything a dialog view displays; only the wrapped body gives sized items and images lines of their own.
     *
     * @param itemLight the light level of items without one written, for when the view is drawn in the world.
     */
    public static DialogPayloads.DialogView apply(DialogPayloads.DialogView view, int itemLight) {
        return apply(view, itemLight, null);
    }

    /**
     * @param npc the NPC who is talking, for {@code {npc_head}}; null where there is none (the default face shows).
     */
    public static DialogPayloads.DialogView apply(DialogPayloads.DialogView view, int itemLight,
                                                  @Nullable net.ledok.npcsld.client.dialog.InlineIcons.NpcFace npc) {
        List<DialogPayloads.OptionView> options = new ArrayList<>();
        for (DialogPayloads.OptionView o : view.options()) {
            options.add(new DialogPayloads.OptionView(o.index(), apply(o.text(), false, itemLight, npc), o.enabled()));
        }
        return new DialogPayloads.DialogView(apply(view.speaker(), false, itemLight, npc), apply(view.text(), true, itemLight, npc),
                options, view.canContinue(), view.style(), view.presentation(), view.autoContinueTicks(), view.highlight());
    }

    /** Wrapped dialog text (a line's body, a bubble): sized items and images get lines of their own. */
    public static Component apply(Component text) {
        return apply(text, true);
    }

    /** @param blocks false for one-line text (options, speaker names, progress labels), where everything stays inline. */
    public static Component apply(Component text, boolean blocks) {
        return apply(text, blocks, net.ledok.npcsld.client.dialog.InlineIcons.DEFAULT_ITEM_LIGHT);
    }

    /**
     * @param blocks    false for one-line text, which also loses its headings and size spans (drawn at normal size)
     *                  before icons are made.
     * @param itemLight the light level of items without one written, for text drawn in the world.
     */
    public static Component apply(Component text, boolean blocks, int itemLight) {
        return apply(text, blocks, itemLight, null);
    }

    /** @param npc the NPC who is talking, for {@code {npc_head}}; null where there is none (the default face shows). */
    public static Component apply(Component text, boolean blocks, int itemLight,
                                  @Nullable net.ledok.npcsld.client.dialog.InlineIcons.NpcFace npc) {
        Component resolved = net.ledok.npcsld.client.dialog.ClientLangText.resolve(text);
        if (!blocks) resolved = net.ledok.vectorlib.text.TextSize.strip(resolved);
        return net.ledok.npcsld.client.dialog.InlineIcons.apply(keys(resolved), blocks, itemLight, npc);
    }

    private static Component keys(Component text) {
        if (!text.getString().contains("{key:")) return text;
        MutableComponent out = Component.empty();
        text.visit((style, str) -> {
            out.append(Component.literal(replace(str)).withStyle(style));
            return Optional.<Void>empty();
        }, Style.EMPTY);
        return out;
    }

    private static String replace(String s) {
        Matcher m = KEY.matcher(s);
        if (!m.find()) return s;
        StringBuilder sb = new StringBuilder();
        do {
            m.appendReplacement(sb, Matcher.quoteReplacement(keyName(m.group(1)).orElse(m.group())));
        } while (m.find());
        m.appendTail(sb);
        return sb.toString();
    }

    /** The bound key's display name for a mapping, e.g. "E" for key.inventory. */
    public static Optional<String> keyName(String mapping) {
        KeyMapping km = ClientWatches.byName(mapping);
        if (km == null) return Optional.empty();
        if (km.isUnbound()) return Optional.of(ChatFormatting.stripFormatting(
                Component.translatable("key.keyboard.unknown").getString()));
        return Optional.of(km.getTranslatedKeyMessage().getString());
    }
}
