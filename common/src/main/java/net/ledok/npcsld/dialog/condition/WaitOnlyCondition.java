package net.ledok.npcsld.dialog.condition;

/**
 * Marker for conditions that only mean something while a wait_for watches them — typically event-fed
 * counters with no persistent lifetime total ("cast a spell 3 times"), where only growth since the wait
 * armed is well-defined. Outside a wait_for such a condition evaluates false, and the validator warns.
 */
public interface WaitOnlyCondition {
}
