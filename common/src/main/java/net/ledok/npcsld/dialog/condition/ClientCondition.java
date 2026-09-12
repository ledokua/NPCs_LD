package net.ledok.npcsld.dialog.condition;

/**
 * Marker for conditions the server cannot see (key presses, the player's own screens): inside a wait_for,
 * the condition is shipped to the client, watched there each frame, and reported back with one packet.
 * Anywhere else — a Condition node, option gating, bubbles — it evaluates false; the validator warns.
 * <p>
 * The client's report is trusted, which is fine for tutorials: skipping your own tutorial only cheats
 * yourself. Don't hang rare rewards off one.
 */
public interface ClientCondition {
}
