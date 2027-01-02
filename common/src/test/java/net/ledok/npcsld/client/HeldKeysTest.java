package net.ledok.npcsld.client;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A jump held while a line comes up is no answer to it. */
class HeldKeysTest {
    private static final int SPACE = 32, ENTER = 257;
    private static final int[] KEYS = { SPACE, ENTER };

    @Test
    void aKeyHeldSinceBeforeCountsAfterItsRelease() {
        HeldKeys held = new HeldKeys();
        held.lineAppeared(Set.of(SPACE)::contains, KEYS);
        assertTrue(held.contains(SPACE));
        assertFalse(held.contains(ENTER), "pressed for this line");
        held.released(SPACE);
        assertFalse(held.contains(SPACE));
    }

    @Test
    void theNextLineAsksAnew() {
        HeldKeys held = new HeldKeys();
        held.lineAppeared(Set.of(SPACE)::contains, KEYS);
        held.lineAppeared(Set.of(ENTER)::contains, KEYS);
        assertFalse(held.contains(SPACE));
        assertTrue(held.contains(ENTER));
    }
}
