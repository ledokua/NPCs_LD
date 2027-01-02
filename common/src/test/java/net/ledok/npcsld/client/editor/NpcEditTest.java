package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.npc.NpcData;
import net.ledok.npcsld.npc.SkinSource;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Two editors at one NPC, and the way a change takes to the server and back. */
class NpcEditTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private NpcData npc = NpcData.DEFAULT;
    private String sent;
    private long now;
    private final NpcEdit edit = new NpcEdit(() -> npc, json -> sent = json, () -> now);

    /** What the server does with it, as the client sees it after the sync. */
    private void arrive() { npc = NpcData.CODEC.parse(DialogManager.ops(), JsonParser.parseString(sent)).getOrThrow(); }

    @Test
    void aChangeKeepsWhatSomebodyElseChanged() {
        edit.send(edit.now().withSilent(true));
        arrive();
        npc = npc.withSkin(new SkinSource.Player("Alex")); // somebody else
        edit.send(edit.now().withNoGravity(true));
        arrive();
        assertEquals(new SkinSource.Player("Alex"), npc.skin());
        assertTrue(npc.silent() && npc.noGravity());
    }

    @Test
    void twoQuickChangesAreBothKept() {
        edit.send(edit.now().withSilent(true));
        now += 50; // nothing came back yet
        edit.send(edit.now().withNoGravity(true));
        arrive();
        assertTrue(npc.silent() && npc.noGravity());
    }

    @Test
    void theFirstOfTwoChangesArrivingDoesNotTakeTheSecondBack() {
        edit.send(edit.now().withSilent(true));
        String first = sent;
        edit.send(edit.now().withNoGravity(true));
        String second = sent;
        sent = first;
        arrive();
        edit.send(edit.now().withSkin(new SkinSource.Player("Alex")));
        String third = sent;
        sent = second;
        arrive();
        assertTrue(edit.now().skin() instanceof SkinSource.Player);
        sent = third;
        arrive();
        assertTrue(npc.silent() && npc.noGravity());
    }

    @Test
    void aRefusedChangeIsForgotten() {
        edit.send(edit.now().withSilent(true));
        now += 10_000;
        assertEquals(npc, edit.now());
    }
}
