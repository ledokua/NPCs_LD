package net.ledok.npcsld.client.npc;

import net.ledok.npcsld.npc.SkinSource;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A skin that didn't load is asked for again, but not in every frame. */
class SkinTriesTest {
    private final SkinTries tries = new SkinTries();
    private final SkinSource skin = new SkinSource.Url("https://example.com/skin.png");

    @Test
    void aFailureIsNotForGood() {
        assertTrue(tries.begin(skin, 0));
        assertFalse(tries.begin(skin, 16));
        assertFalse(tries.begin(skin, SkinTries.AGAIN_AFTER - 1));
        assertTrue(tries.begin(skin, SkinTries.AGAIN_AFTER));
        assertFalse(tries.begin(skin, SkinTries.AGAIN_AFTER + 1));
    }

    @Test
    void oneThatLoadedIsNotAskedForAgain() {
        tries.begin(skin, 0);
        assertTrue(tries.open(skin));
        tries.end(skin);
        assertFalse(tries.open(skin));
    }

    @Test
    void anotherServerIsAnotherChance() {
        tries.begin(skin, 0);
        assertEquals(List.of(skin), tries.endAll());
        assertTrue(tries.begin(skin, 1));
    }
}
