package net.ledok.npcsld.client.quest;

import net.ledok.npcsld.network.ReputationPayloads;
import net.ledok.npcsld.network.ReputationPayloads.Standing;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What the server last said of how people regard this player. */
public final class ClientStandings {
    private static final Map<ResourceLocation, Standing> KNOWN = new LinkedHashMap<>();
    private static int version;

    private ClientStandings() {}

    public static void handle(ReputationPayloads.Standings payload) {
        ClientJournal.server();
        if (payload.all()) KNOWN.clear();
        for (Standing s : payload.standings()) {
            Standing before = KNOWN.put(s.id(), s);
            if (s.change() != 0) QuestNotices.standing(before, s);
        }
        version++;
    }

    static List<Standing> all() { return List.copyOf(KNOWN.values()); }

    /** Changes whenever any of them does. */
    static int version() { return version; }

    static void clear() {
        KNOWN.clear();
        version++;
    }
}
