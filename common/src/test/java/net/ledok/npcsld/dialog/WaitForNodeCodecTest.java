package net.ledok.npcsld.dialog;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.condition.FlagCondition;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.WaitForNode;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaitForNodeCodecTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    @Test
    void roundTripsThroughGraphNodeCodec() {
        WaitForNode node = WaitForNode.of("wf", FlagCondition.isSet("done"), 600).withAbandonRadius(32);
        JsonElement json = GraphNode.CODEC.encodeStart(JsonOps.INSTANCE, node).getOrThrow();
        GraphNode back = GraphNode.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        WaitForNode wf = assertInstanceOf(WaitForNode.class, back);
        assertEquals("wf", wf.id());
        assertEquals(600, wf.timeoutTicks());
        assertEquals(32, wf.abandonRadius());
        assertEquals(1, wf.conditions().size());
        assertInstanceOf(FlagCondition.class, wf.conditions().get(0));
    }

    @Test
    void defaultsAreOmittedFromJson() {
        WaitForNode node = WaitForNode.of("wf", FlagCondition.isSet("done"), 0); // 0/0 are the defaults
        JsonObject json = GraphNode.CODEC.encodeStart(JsonOps.INSTANCE, node).getOrThrow().getAsJsonObject();
        assertFalse(json.has("timeout_ticks"));
        assertFalse(json.has("abandon_radius"));
        assertFalse(json.has("mode")); // 'all' is the default
        assertFalse(json.has("condition")); // only ever read (legacy), never written
        assertTrue(json.has("conditions"));
    }

    /** Graphs saved before multi-condition waits stored one condition under "condition". */
    @Test
    void parsesMinimalLegacyJsonWithDefaults() {
        JsonElement json = JsonParser.parseString("""
                {"type": "npcs_ld:wait_for", "id": "wf",
                 "condition": {"type": "npcs_ld:talked_again"}}""");
        WaitForNode wf = assertInstanceOf(WaitForNode.class, GraphNode.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
        // Both default off: a quest step must not silently close on time or distance (see the codec).
        assertEquals(0, wf.timeoutTicks());
        assertEquals(0.0, wf.abandonRadius());
        assertEquals(1, wf.conditions().size());
        assertEquals(WaitForNode.Mode.ALL, wf.mode());
    }

    @Test
    void multiConditionRoundTripsWithMode() {
        WaitForNode node = WaitForNode.of("wf", FlagCondition.isSet("a"), 600)
                .withAddedCondition(FlagCondition.isSet("b"))
                .withMode(WaitForNode.Mode.ANY);
        JsonElement json = GraphNode.CODEC.encodeStart(JsonOps.INSTANCE, node).getOrThrow();
        WaitForNode wf = assertInstanceOf(WaitForNode.class, GraphNode.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
        assertEquals(2, wf.conditions().size());
        assertEquals(WaitForNode.Mode.ANY, wf.mode());
    }

    @Test
    void modeCombines() {
        assertTrue(WaitForNode.Mode.ALL.combine(new boolean[]{true, true}));
        assertFalse(WaitForNode.Mode.ALL.combine(new boolean[]{true, false}));
        assertTrue(WaitForNode.Mode.ANY.combine(new boolean[]{false, true}));
        assertFalse(WaitForNode.Mode.ANY.combine(new boolean[]{false, false}));
        // No conditions can never pass — an empty wait only times out.
        assertFalse(WaitForNode.Mode.ALL.combine(new boolean[0]));
        assertFalse(WaitForNode.Mode.ANY.combine(new boolean[0]));
    }
}
