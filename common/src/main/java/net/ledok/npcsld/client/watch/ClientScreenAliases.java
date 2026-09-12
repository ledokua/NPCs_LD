package net.ledok.npcsld.client.watch;

import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Names for screens the screen_open condition can watch for. Vanilla registers {@code inventory}; compat
 * modules add theirs ({@code ftbquests:book}, {@code puffish_skills:screen}) behind their mod guards, so a
 * predicate touching foreign classes is only ever registered — and run — with the mod present. A spec that
 * matches no alias falls back to the screen's class name (full or simple), so any screen stays reachable.
 */
public final class ClientScreenAliases {
    private static final Map<String, Predicate<Screen>> ALIASES = new LinkedHashMap<>();

    private ClientScreenAliases() {}

    public static void register(String id, Predicate<Screen> matcher) {
        ALIASES.put(id, matcher);
    }

    /** Registered alias ids, for the editor's picker. */
    public static List<String> ids() {
        return new ArrayList<>(ALIASES.keySet());
    }

    /** Does the open {@code screen} match {@code spec}? Blank spec = any screen at all. */
    public static boolean test(String spec, @Nullable Screen screen) {
        if (screen == null) return false;
        if (spec == null || spec.isBlank()) return true;
        Predicate<Screen> alias = ALIASES.get(spec);
        if (alias != null) {
            try {
                return alias.test(screen);
            } catch (Throwable t) {
                return false; // a compat matcher must never take the watch loop down
            }
        }
        return screen.getClass().getName().equals(spec) || screen.getClass().getSimpleName().equals(spec);
    }
}
