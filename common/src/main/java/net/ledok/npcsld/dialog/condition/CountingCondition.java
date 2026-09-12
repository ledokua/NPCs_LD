package net.ledok.npcsld.dialog.condition;

import net.ledok.npcsld.dialog.DialogContext;

/**
 * A condition backed by a running per-player count (vanilla statistics: blocks broken, entities killed).
 * Inside a wait_for the count is snapshotted when the wait arms and the condition passes once it has grown
 * by {@link #amount()} — "break 5 logs <em>now</em>", not "have ever broken 5". Anywhere else, plain
 * {@code test} checks the lifetime total instead.
 */
public interface CountingCondition {
    /** The player's current total (lifetime). */
    long count(DialogContext ctx);

    /** How much the count must grow (wait_for) or reach (elsewhere). */
    int amount();
}
