package net.ledok.npcsld.client.watch;

import net.ledok.npcsld.network.DialogPayloads;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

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
 */
public final class ClientKeyText {
    private static final Pattern KEY = Pattern.compile("\\{key:([A-Za-z0-9_.\\-]+)}");

    private ClientKeyText() {}

    /** Apply to everything a dialog view displays. */
    public static DialogPayloads.DialogView apply(DialogPayloads.DialogView view) {
        List<DialogPayloads.OptionView> options = new ArrayList<>();
        for (DialogPayloads.OptionView o : view.options()) {
            options.add(new DialogPayloads.OptionView(o.index(), apply(o.text()), o.enabled()));
        }
        return new DialogPayloads.DialogView(apply(view.speaker()), apply(view.text()), options,
                view.canContinue(), view.style(), view.presentation(), view.autoContinueTicks());
    }

    public static Component apply(Component text) {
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
