package net.ledok.npcsld.dialog;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.condition.EquipmentCondition;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.RandomNode;
import net.ledok.npcsld.dialog.node.WaitForNode;
import net.ledok.npcsld.npc.NpcData;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EquipmentSlot;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Codec-level rejections and validator checks added for the 2026-09 issue pass. */
class GraphCodecChecksTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static String line(String id) {
        return "{\"id\":\"" + id + "\",\"type\":\"npcs_ld:dialog\",\"text\":\"hi\"}";
    }

    @Test
    void duplicateNodeIdIsAParseError() {
        String json = "{\"nodes\":[" + line("a") + "," + line("a") + "],\"entries\":[{\"target\":\"a\"}]}";
        var result = DialogGraph.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json));
        assertTrue(result.isError(), "duplicate ids must not parse");
        assertTrue(result.error().orElseThrow().message().contains("duplicate node id 'a'"), result.error().orElseThrow().message());
    }

    @Test
    void presentationMustBeKnown() {
        String bad = "{\"id\":\"a\",\"type\":\"npcs_ld:dialog\",\"text\":\"hi\",\"presentation\":\"pined\"}";
        assertTrue(net.ledok.npcsld.dialog.node.GraphNode.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(bad)).isError());
        for (String ok : DialogNode.PRESENTATIONS) {
            String good = "{\"id\":\"a\",\"type\":\"npcs_ld:dialog\",\"text\":\"hi\",\"presentation\":\"" + ok + "\"}";
            assertTrue(net.ledok.npcsld.dialog.node.GraphNode.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(good)).isSuccess(), ok);
        }
    }

    @Test
    void equipmentSlotNamesAreValidated() {
        assertTrue(EquipmentCondition.SLOT_CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("\"hand\"")).isError());
        assertTrue(EquipmentCondition.SLOT_CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("\"body\"")).isError());
        assertEquals(EquipmentSlot.OFFHAND, EquipmentCondition.SLOT_CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("\"offhand\"")).getOrThrow());
        assertTrue(NpcData.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"hidden_equipment\":[\"body\"]}")).isError());
    }

    @Test
    void randomWarnsWhenWiredPastItsWeights() {
        DialogGraph g = DialogGraph.builder()
                .node(new RandomNode(net.ledok.npcsld.dialog.node.GraphNode.Common.of("r"), List.of(1.0)))
                .node(DialogNode.of("a", Component.literal("a")))
                .node(DialogNode.of("b", Component.literal("b")))
                .entry("r")
                .edge("r", RandomNode.portName(0), "a", PortDef.IN)
                .edge("r", RandomNode.portName(1), "b", PortDef.IN)
                .build();
        var problems = GraphValidator.validate(g);
        assertTrue(problems.stream().anyMatch(p -> p.nodeId().equals("r") && p.message().contains("weights")), problems.toString());
    }

    @Test
    void twoClientConditionsInOneWaitIsAnError() {
        var wf = new WaitForNode(net.ledok.npcsld.dialog.node.GraphNode.Common.of("w"),
                List.of(new net.ledok.npcsld.dialog.condition.KeyCondition("key.jump", 0), new net.ledok.npcsld.dialog.condition.KeyCondition("key.sneak", 0)),
                WaitForNode.Mode.ALL, 0, 0, false, "");
        DialogGraph g = DialogGraph.builder()
                .node(DialogNode.of("a", Component.literal("a")))
                .node(wf)
                .entry("a")
                .edge("a", PortDef.NEXT, "w", PortDef.IN)
                .build();
        assertTrue(GraphValidator.validate(g).stream().anyMatch(p -> p.severity() == GraphValidator.Severity.ERROR && "w".equals(p.nodeId())));
    }
}
