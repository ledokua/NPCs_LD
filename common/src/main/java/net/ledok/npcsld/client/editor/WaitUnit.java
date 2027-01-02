package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.util.Parse;

import java.util.Locale;

/** The unit a Wait node's length is typed in; the node itself counts ticks. */
enum WaitUnit {
    TICKS(1), SECONDS(20), MINUTES(1200);

    /** The longest a Wait node can be. */
    static final int MAX = 72000;

    private final int ticks;

    WaitUnit(int ticks) { this.ticks = ticks; }

    String label() { return name().toLowerCase(Locale.ROOT); }

    /** The biggest unit that shows this many ticks as a whole number. */
    static WaitUnit of(int ticks) {
        return ticks % MINUTES.ticks == 0 ? MINUTES : ticks % SECONDS.ticks == 0 ? SECONDS : TICKS;
    }

    String show(int length) {
        double n = length / (double) ticks;
        return n == Math.rint(n) ? String.valueOf((long) n) : String.format(Locale.ROOT, "%.3f", n).replaceAll("0+$", "");
    }

    /** What is typed in this unit as ticks; {@code before} while it is no number. */
    int ticks(String typed, int before) { return (int) Math.max(1, Math.min(MAX, Math.round(length(typed, before)))); }

    boolean tooLong(String typed) { return length(typed, 0) > MAX; }

    private double length(String typed, int before) {
        double n = Parse.doubleOr(typed, Double.NaN);
        return Double.isNaN(n) ? before : n * ticks;
    }
}
