package net.ledok.npcsld.dialog;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.action.GiveItemAction;
import net.ledok.npcsld.dialog.action.RunCommandAction;
import net.ledok.npcsld.dialog.action.FlagOpAction;
import net.ledok.npcsld.dialog.condition.FlagCondition;
import net.ledok.npcsld.dialog.condition.ItemCondition;
import net.ledok.npcsld.dialog.node.ActionNode;
import net.ledok.npcsld.dialog.node.ConditionNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GateNode;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DialogGraphCodecTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static DialogGraph sample() {
        return DialogGraph.builder()
                .title("Sample")
                .node(DialogNode.of("hello", Component.literal("Hi there")).withPos(new NodePos(10, 20)))
                .node(OptionNode.of("yes", Component.translatable("npcs_ld.option.yes")))
                .node(new OptionNode(GraphNode.Common.of("no"), Component.literal("No"), OptionNode.LockMode.DISABLE))
                .node(ConditionNode.of("has_emeralds", new ItemCondition(BuiltInRegistries.ITEM.wrapAsHolder(Items.EMERALD), 2)))
                .node(ActionNode.of("act",
                        new FlagOpAction(FlagOpAction.Op.SET, "met", "true"),
                        new GiveItemAction(BuiltInRegistries.ITEM.wrapAsHolder(Items.BREAD), 3),
                        new RunCommandAction("say hi", DialogContext.RunAs.PLAYER, 0)))
                .node(ConditionNode.of("c1", FlagCondition.isSet("met")))
                .node(ConditionNode.of("c2", new FlagCondition("quest", Optional.of("done"))))
                .node(GateNode.of("gate", GateNode.Mode.AND))
                .node(new GroupNode(GraphNode.Common.of("grp"), "Side quest", DialogGraph.builder()
                        .node(new net.ledok.npcsld.dialog.node.InputPinNode(GraphNode.Common.of("in", 0, 0)))
                        .node(DialogNode.of("inner", Component.literal("inside")).withPos(new NodePos(200, 0)))
                        .node(new net.ledok.npcsld.dialog.node.OutputPinNode(GraphNode.Common.of("out", 400, 0)))
                        .edge("in", PortDef.OUT, "inner", PortDef.IN)
                        .flow("inner", "out")
                        .build()))
                .edge("hello", PortDef.OPTIONS, "yes", PortDef.IN)
                .edge("hello", PortDef.OPTIONS, "has_emeralds", PortDef.IN)
                .edge("has_emeralds", PortDef.TRUE, "no", PortDef.IN)
                .flow("yes", "act")
                .flow("act", "gate")
                .edge("c1", PortDef.VALUE, "gate", PortDef.INPUTS)
                .edge("c2", PortDef.VALUE, "gate", PortDef.INPUTS)
                .edge("gate", PortDef.TRUE, "grp", PortDef.IN)
                .entry("c1")
                .entry("hello")
                .build();
    }

    @Test
    void roundTripIsStable() {
        DialogGraph g = sample();
        String json = DialogManager.toJson(g);
        DialogGraph back = DialogManager.fromJson(json);
        assertEquals(json, DialogManager.toJson(back), "second encode must equal first");
        assertEquals(g.nodes().keySet(), back.nodes().keySet());
        assertEquals(g.edges(), back.edges());
        assertEquals(2, back.entries().size());
        assertEquals("c1", back.entries().get(0).target(), "entries keep authoring order");
        assertEquals(new NodePos(10, 20), back.node("hello").pos());
        assertInstanceOf(GroupNode.class, back.node("grp"));
        assertEquals("inside", ((DialogNode) ((GroupNode) back.node("grp")).graph().node("inner")).text().getString());
    }

    @Test
    void sampleValidates() {
        List<GraphValidator.Problem> problems = GraphValidator.validate(sample());
        assertFalse(GraphValidator.hasErrors(problems), problems.toString());
    }

    @Test
    void validatorCatchesStructuralErrors() {
        DialogGraph bad = DialogGraph.builder()
                .node(DialogNode.of("a", Component.literal("a")))
                .node(OptionNode.of("o", Component.literal("o")))
                .node(ConditionNode.of("c", FlagCondition.isSet("x")))
                .flow("a", "missing")                          // unknown target
                .flow("a", "o")                                 // option from 'next' instead of 'options'
                .edge("c", PortDef.VALUE, "a", PortDef.IN)      // kind mismatch BOOL -> FLOW
                .edge("a", "nope", "c", PortDef.IN)             // unknown port
                .entry("ghost")                                 // unknown entry target
                .build();
        List<GraphValidator.Problem> problems = GraphValidator.validate(bad);
        assertTrue(GraphValidator.hasErrors(problems));
        String all = problems.toString();
        assertTrue(all.contains("unknown node 'missing'"), all);
        assertTrue(all.contains("options may only be connected"), all);
        assertTrue(all.contains("kind mismatch"), all);
        assertTrue(all.contains("no output port 'nope'"), all);
        assertTrue(all.contains("unknown node 'ghost'"), all);
    }

    @Test
    void legacyGroupMigratesToPins() {
        String json = """
                {"nodes":[{"type":"npcs_ld:group","id":"g","graph":{
                    "nodes":[{"type":"npcs_ld:dialog","id":"d","text":"x"}],
                    "entries":[{"target":"d"}]}}],
                 "entries":[{"target":"g"}]}
                """;
        DialogGraph g = DialogManager.fromJson(json);
        GroupNode grp = assertInstanceOf(GroupNode.class, g.node("g"));
        assertEquals(1, grp.inputPins().size(), "old entry-style group gains an input pin");
        assertEquals("in", grp.inputPins().get(0).id(), "pin named 'in' keeps old outer wires working");
        assertEquals(1, grp.outputPins().size());
        assertEquals("next", grp.outputPins().get(0).id());
        assertTrue(grp.graph().entries().isEmpty(), "sub-graph entries are replaced by the pin");
        assertEquals("d", grp.graph().outgoing("in", PortDef.OUT).get(0).toNode());
        assertEquals("next", grp.graph().outgoing("d", PortDef.NEXT).get(0).toNode(), "free flow ends wire to the output pin");
    }

    @Test
    void valuePinsCrossGroupBoundary() {
        DialogGraph g = DialogGraph.builder()
                .node(DialogNode.of("d", Component.literal("hi")))
                .node(GateNode.of("gate", GateNode.Mode.AND))
                .node(new GroupNode(GraphNode.Common.of("checks"), "Checks", DialogGraph.builder()
                        .node(ConditionNode.of("met", FlagCondition.isSet("met")))
                        .node(new net.ledok.npcsld.dialog.node.OutputPinNode(GraphNode.Common.of("ok", 200, 0), PortDef.Kind.BOOL))
                        .edge("met", PortDef.VALUE, "ok", PortDef.IN)
                        .build()))
                .edge("checks", "ok", "gate", PortDef.INPUTS)
                .edge("gate", PortDef.TRUE, "d", PortDef.IN)
                .entry("gate")
                .build();
        List<GraphValidator.Problem> problems = GraphValidator.validate(g);
        assertFalse(GraphValidator.hasErrors(problems), problems.toString());
        DialogGraph back = DialogManager.fromJson(DialogManager.toJson(g));
        GroupNode grp = assertInstanceOf(GroupNode.class, back.node("checks"));
        assertEquals(PortDef.Kind.BOOL, grp.outputPins().get(0).kind(), "pin kind survives the round trip");
        assertEquals(PortDef.Kind.BOOL, grp.ports().get(0).kind(), "the group's port is boolean");
    }

    @Test
    void itemConditionWithCustomDataRoundTrips() {
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putBoolean("is_quest_item", true);
        var patch = net.minecraft.core.component.DataComponentPatch.builder()
                .set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                        net.minecraft.world.item.component.CustomData.of(tag))
                .build();
        var cond = new ItemCondition(BuiltInRegistries.ITEM.wrapAsHolder(Items.CARROT), 1, true, Optional.of(patch));
        JsonElement json = net.ledok.npcsld.dialog.condition.Condition.CODEC
                .encodeStart(JsonOps.INSTANCE, cond).getOrThrow();
        var back = (ItemCondition) net.ledok.npcsld.dialog.condition.Condition.CODEC
                .parse(JsonOps.INSTANCE, json).getOrThrow();
        assertTrue(back.matchData());
        assertTrue(back.data().isPresent(), "custom_data survives the round trip");
        assertEquals(cond.data(), back.data());
    }

    @Test
    void itemConditionAcceptsTags() {
        var parsed = ItemCondition.parseItem("#minecraft:planks");
        assertTrue(parsed.isPresent() && parsed.get().left().isPresent(), "#id parses as a tag");
        var cond = new ItemCondition(parsed.get(), 3, false, Optional.empty());
        JsonElement json = net.ledok.npcsld.dialog.condition.Condition.CODEC
                .encodeStart(JsonOps.INSTANCE, cond).getOrThrow();
        assertTrue(json.toString().contains("#minecraft:planks"), json.toString());
        var back = (ItemCondition) net.ledok.npcsld.dialog.condition.Condition.CODEC
                .parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals("#minecraft:planks", back.itemString());
        assertEquals(3, back.count());
    }

    @Test
    void permissionCheckFlagsCommands() {
        DialogGraph g = DialogGraph.builder()
                .node(ActionNode.of("cmd", new RunCommandAction("op me", DialogContext.RunAs.NPC, 4)))
                .entry("cmd").build();
        assertTrue(GraphValidator.hasErrors(GraphValidator.validate(g, 2)));
        assertFalse(GraphValidator.hasErrors(GraphValidator.validate(g, 4)));
    }

    @Test
    void bundledExampleLoadsAndValidates() throws Exception {
        try (InputStream in = DialogGraphCodecTest.class.getResourceAsStream("/data/npcs_ld/npc_dialogs/example_farmer.json")) {
            assertNotNull(in, "example resource missing");
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            JsonElement json = DialogManager.GSON.fromJson(text, JsonElement.class);
            DialogGraph g = DialogGraph.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
            assertEquals(29, g.nodes().size());
            List<GraphValidator.Problem> problems = GraphValidator.validate(g);
            assertFalse(GraphValidator.hasErrors(problems), problems.toString());
            assertEquals("Bram", ((DialogNode) g.node("greet_first")).speaker().orElseThrow().getString());
            // The carrot-picking step: a pinned line flows into a wait_for showing a labelled progress bar.
            var wait = (net.ledok.npcsld.dialog.node.WaitForNode) g.node("wait_carrots");
            assertTrue(wait.showProgress());
            assertEquals("{t:npcs_ld.example_farmer.progress}", wait.progressLabel());
            assertEquals("wait_carrots", g.next("go_farm", PortDef.NEXT).orElseThrow());
            assertEquals("picked_enough", g.next("wait_carrots", PortDef.SUCCESS).orElseThrow());
            // The idle loop lives in the same file: passive entry -> wait -> random -> bubbles -> back.
            assertInstanceOf(net.ledok.npcsld.dialog.node.PassiveEntryNode.class, g.node("passive"));
            assertEquals("idle_wait", g.next("passive", PortDef.NEXT).orElseThrow());
            assertEquals(120, ((net.ledok.npcsld.dialog.node.BubbleNode) g.node("idle_nudge")).effectiveDuration());
            assertFalse(g.incoming("idle_nudge", net.ledok.npcsld.dialog.node.BubbleNode.VISIBLE).isEmpty());
            // ...and every idle line is gated on "not talking to Bram right now".
            assertEquals(2, g.incoming("idle_nudge", net.ledok.npcsld.dialog.node.BubbleNode.VISIBLE).size());
            assertInstanceOf(net.ledok.npcsld.dialog.condition.TalkingCondition.class,
                    ((net.ledok.npcsld.dialog.node.ConditionNode) g.node("cond_talking")).condition());
            assertEquals(DialogManager.toJson(g), DialogManager.toJson(DialogManager.fromJson(DialogManager.toJson(g))));
        }
    }
}
