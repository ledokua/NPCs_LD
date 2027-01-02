package net.ledok.npcsld.client;

import java.util.HashSet;
import java.util.Set;
import java.util.function.IntPredicate;

/** Keys that were down already when a line appeared: they were pressed for something else, and count again once let go. */
final class HeldKeys {
    private final Set<Integer> held = new HashSet<>();

    void lineAppeared(IntPredicate down, int[] keys) {
        held.clear();
        for (int key : keys) if (down.test(key)) held.add(key);
    }

    boolean contains(int key) { return held.contains(key); }

    void released(int key) { held.remove(key); }
}
