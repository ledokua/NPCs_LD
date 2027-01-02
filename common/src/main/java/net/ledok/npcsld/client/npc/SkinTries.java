package net.ledok.npcsld.client.npc;

import net.ledok.npcsld.npc.SkinSource;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Skins that were asked for and aren't there, or only as a stand-in: each is asked for again after a while. */
final class SkinTries {
    /** Longer than the 10 minutes for which the game itself remembers that it didn't find a player. */
    static final long AGAIN_AFTER = 11 * 60 * 1000;

    private final Map<SkinSource, Long> next = new ConcurrentHashMap<>();

    /** Whether to ask for it now; not again then, until it is time. */
    boolean begin(SkinSource source, long now) {
        Long at = next.get(source);
        if (at != null && now < at) return false;
        next.put(source, now + AGAIN_AFTER);
        return true;
    }

    /** Still to be had; false for one that is there for good, or was never asked for. */
    boolean open(SkinSource source) { return !next.isEmpty() && next.containsKey(source); }

    /** It is there, or is to be asked for anew. */
    void end(SkinSource source) { next.remove(source); }

    /** Ends all and says which they were. */
    List<SkinSource> endAll() {
        List<SkinSource> out = List.copyOf(next.keySet());
        out.forEach(next::remove);
        return out;
    }
}
