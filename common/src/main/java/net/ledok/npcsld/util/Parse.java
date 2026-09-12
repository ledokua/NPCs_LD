package net.ledok.npcsld.util;

import net.minecraft.resources.ResourceLocation;

import java.util.Optional;

/** Lenient parsing for editor fields: a value that does not parse keeps what was there. */
public final class Parse {
    private Parse() {}

    public static int intOr(String s, int dflt) {
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return dflt; }
    }

    public static long longOr(String s, long dflt) {
        try { return Long.parseLong(s.trim()); } catch (NumberFormatException e) { return dflt; }
    }

    public static double doubleOr(String s, double dflt) {
        try { return Double.parseDouble(s.trim()); } catch (NumberFormatException e) { return dflt; }
    }

    public static Optional<ResourceLocation> id(String s) {
        return Optional.ofNullable(ResourceLocation.tryParse(s.trim()));
    }
}
