package net.ledok.npcsld.client.dialog;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.Optional;

/** Cuts a styled component to its first {@code n} characters, preserving formatting runs. */
final class ComponentSlicer {
    private ComponentSlicer() {}

    static int length(Component c) {
        return c.getString().length();
    }

    static Component head(Component c, int n) {
        if (n <= 0) return Component.empty();
        MutableComponent out = Component.empty();
        int[] left = { n };
        c.visit((style, text) -> {
            if (left[0] <= 0) return Optional.of(true);
            String part = text.length() <= left[0] ? text : text.substring(0, left[0]);
            left[0] -= part.length();
            out.append(Component.literal(part).withStyle(style));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }
}
