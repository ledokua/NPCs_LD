package net.ledok.npcsld.dialog;

import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.ExpandableNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.condition.AttributeCondition;
import net.ledok.npcsld.dialog.node.BubbleNode;
import net.ledok.npcsld.dialog.node.ConditionNode;
import net.ledok.npcsld.dialog.node.MergeNode;
import net.ledok.npcsld.dialog.node.RandomNode;
import net.ledok.npcsld.dialog.node.SplitNode;
import net.ledok.npcsld.network.DialogPayloads;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Split / Merge, the shared expandable-port contract, and the hand-written DialogView stream codec. */
class FlowNodesTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    // ---------------------------------------------------------------- expandable ports

    /** Random, Split and Merge must all agree on what the spare port is and how growing works. */
    @Test
    void everyExpandableNodeGrowsTheSameWay() {
        for (ExpandableNode ex : List.of(RandomNode.of("r"), SplitNode.of("s"), MergeNode.of("m"))) {
            int slots = ex.slots();
            assertEquals(ex.slotPort(slots), ex.sparePort(), "spare is the port one past the last real slot");

            GraphNode grown = ex.grown();
            assertEquals(slots + 1, ((ExpandableNode) grown).slots());
            // The old spare is now real, and a fresh one appeared after it.
            assertEquals(ex.sparePort(), ((ExpandableNode) grown).slotPort(slots));
            assertTrue(portNames(grown).contains(((ExpandableNode) grown).sparePort()));
        }
    }

    @Test
    void everyExpandableNodeShowsExactlyOneSparePort() {
        for (GraphNode n : List.of(RandomNode.of("r"), SplitNode.of("s"), MergeNode.of("m"))) {
            ExpandableNode ex = (ExpandableNode) n;
            // slots() real ports plus the spare, all present and distinct.
            for (int i = 0; i <= ex.slots(); i++) assertTrue(portNames(n).contains(ex.slotPort(i)), ex.slotPort(i));
            assertEquals(ex.slots() + 1, portNames(n).stream().filter(p -> p.startsWith(ex.slotPort(0).replaceAll("\\d+$", ""))).count());
        }
    }

    @Test
    void shrinkingKeepsTheWeightsThatSurvive() {
        RandomNode r = (RandomNode) RandomNode.of("r").withSlots(4);
        RandomNode weighted = r.withWeight(0, 7).withWeight(3, 9);
        RandomNode shrunk = (RandomNode) weighted.withSlots(2);
        assertEquals(2, shrunk.slots());
        assertEquals(7.0, shrunk.weights().get(0));
        assertEquals(1.0, shrunk.weights().get(1)); // untouched slot keeps its default
    }

    @Test
    void slotCountNeverDropsBelowOne() {
        assertEquals(1, ((ExpandableNode) SplitNode.of("s").withSlots(0)).slots());
        assertEquals(1, ((ExpandableNode) MergeNode.of("m").withSlots(-3)).slots());
        assertEquals(SplitNode.MAX_EXITS, ((ExpandableNode) SplitNode.of("s").withSlots(9999)).slots());
    }

    private static List<String> portNames(GraphNode n) {
        return n.ports().stream().map(PortDef::name).toList();
    }

    // ---------------------------------------------------------------- codecs

    @Test
    void splitAndMergeRoundTripThroughJson() {
        for (GraphNode n : List.of(SplitNode.of("s").withSlots(5), MergeNode.of("m").withSlots(3))) {
            DialogGraph g = DialogGraph.builder().node(n).build();
            var json = DialogGraph.CODEC.encodeStart(JsonOps.INSTANCE, g).getOrThrow();
            DialogGraph back = DialogGraph.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
            assertEquals(((ExpandableNode) n).slots(), ((ExpandableNode) back.node(n.id())).slots());
            assertSame(n.type(), back.node(n.id()).type());
        }
    }

    @Test
    void dialogNodeCarriesAutoContinueThroughEveryWither() {
        DialogNode d = DialogNode.of("d", Component.literal("hi")).withAutoContinue(60);
        assertEquals(60, d.autoContinue());
        // The field has to survive every copy, or it silently resets on a canvas drag or a rename.
        assertEquals(60, d.withPos(new NodePos(9, 9)).autoContinue());
        assertEquals(60, d.withId("other").autoContinue());
        assertEquals(60, d.withText(Component.literal("bye")).autoContinue());
        assertEquals(60, d.withPriority(3).autoContinue());
        assertEquals(60, d.withPresentation(Optional.of("in_world")).autoContinue());
        assertEquals(60, d.withStyle(Optional.of(ResourceLocation.parse("npcs_ld:holo"))).autoContinue());
        assertEquals(0, d.withAutoContinue(-5).autoContinue());
    }

    @Test
    void listFieldsRoundTripThroughTheirCsvForm() {
        List<String> ids = List.of("spell_engine:fireball", "spell_engine:frost_nova");
        String csv = net.ledok.npcsld.client.editor.SuggestionPicker.joinList(ids);
        assertEquals(ids, net.ledok.npcsld.client.editor.SuggestionPicker.splitList(csv));
        assertEquals(List.of("a:b"), net.ledok.npcsld.client.editor.SuggestionPicker.splitList(" a:b , , "));
        assertTrue(net.ledok.npcsld.client.editor.SuggestionPicker.splitList("").isEmpty());
    }

    @Test
    void attributeConditionRoundTripsWithOpenEndedBounds() {
        // Unbounded sides encode to nothing and must come back as the same sentinels, not as 0.
        AttributeCondition c = new AttributeCondition(ResourceLocation.withDefaultNamespace("generic.max_health"), 20, Double.MAX_VALUE);
        DialogGraph g = DialogGraph.builder().node(ConditionNode.of("a", c)).build();
        var json = DialogGraph.CODEC.encodeStart(JsonOps.INSTANCE, g).getOrThrow();
        AttributeCondition back = (AttributeCondition) ((ConditionNode) DialogGraph.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().node("a")).condition();
        assertEquals(c.attribute(), back.attribute());
        assertEquals(20.0, back.min());
        assertEquals(Double.MAX_VALUE, back.max());
    }

    @Test
    void bubbleKeepsItsStyleOverrideThroughEveryWither() {
        BubbleNode b = BubbleNode.of("b", Component.literal("psst"))
                .withStyle(Optional.of(ResourceLocation.parse("npcs_ld:holo")));
        assertEquals(Optional.of(ResourceLocation.parse("npcs_ld:holo")), b.style());
        assertEquals(b.style(), b.withPos(new NodePos(4, 4)).style());
        assertEquals(b.style(), b.withId("other").style());
        assertEquals(b.style(), b.withText(Component.literal("oi")).style());
        assertEquals(b.style(), b.withDuration(80).style());
        assertEquals(b.style(), b.withRange(12).style());
        assertEquals(true, b.withSeeThrough(true).withRange(12).seeThrough());
    }

    @Test
    void bubbleStyleSurvivesJson() {
        BubbleNode b = BubbleNode.of("b", Component.literal("psst"))
                .withStyle(Optional.of(ResourceLocation.parse("npcs_ld:parchment"))).withDuration(90);
        DialogGraph g = DialogGraph.builder().node(b).build();
        var json = DialogGraph.CODEC.encodeStart(JsonOps.INSTANCE, g).getOrThrow();
        BubbleNode back = (BubbleNode) DialogGraph.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().node("b");
        assertEquals(b.style(), back.style());
        assertEquals(90, back.duration());
    }

    /** The bubble payload gained a style field; it is the only per-bubble thing the client cannot re-derive. */
    @Test
    void bubblePayloadSurvivesTheWire() {
        RegistryAccess registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        for (Optional<ResourceLocation> style : List.of(Optional.of(ResourceLocation.parse("npcs_ld:holo")),
                Optional.<ResourceLocation>empty())) {
            DialogPayloads.NpcBubble sent = new DialogPayloads.NpcBubble(42, Component.literal("hi"), 120, style, true);
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
            DialogPayloads.NpcBubble.STREAM_CODEC.encode(buf, sent);
            DialogPayloads.NpcBubble back = DialogPayloads.NpcBubble.STREAM_CODEC.decode(buf);
            assertEquals(0, buf.readableBytes());
            assertEquals(42, back.entityId());
            assertEquals(120, back.durationTicks());
            assertEquals(style, back.style());
            assertEquals(true, back.seeThrough());
        }
    }

    /**
     * DialogView's stream codec is written by hand because vanilla's composite tops out at six components.
     * Encode and decode read the fields in two separate lists, so a desync is invisible until it goes over
     * the wire — this is the test that catches it.
     */
    @Test
    void dialogViewSurvivesTheWire() {
        DialogPayloads.DialogView sent = new DialogPayloads.DialogView(
                Component.literal("Bram"),
                Component.literal("Morning."),
                List.of(new DialogPayloads.OptionView(0, Component.literal("Hello"), true),
                        new DialogPayloads.OptionView(1, Component.literal("Locked"), false)),
                true,
                Optional.of(ResourceLocation.parse("npcs_ld:parchment")),
                Optional.of("in_world"),
                140,
                Optional.of("eden_ld:hub/tab/mail"));

        DialogPayloads.DialogView back = roundTrip(sent);
        assertEquals(sent.speaker().getString(), back.speaker().getString());
        assertEquals(sent.text().getString(), back.text().getString());
        assertEquals(sent.options().size(), back.options().size());
        assertEquals(1, back.options().get(1).index());
        assertEquals(false, back.options().get(1).enabled());
        assertEquals(sent.canContinue(), back.canContinue());
        assertEquals(sent.style(), back.style());
        assertEquals(sent.presentation(), back.presentation());
        assertEquals(140, back.autoContinueTicks());
        assertEquals(Optional.of("eden_ld:hub/tab/mail"), back.highlight());
    }

    @Test
    void dialogViewSurvivesTheWireWithEverythingEmpty() {
        DialogPayloads.DialogView sent = new DialogPayloads.DialogView(
                Component.empty(), Component.empty(), List.of(), false, Optional.empty(), Optional.empty(), 0);
        DialogPayloads.DialogView back = roundTrip(sent);
        assertTrue(back.options().isEmpty());
        assertEquals(Optional.empty(), back.style());
        assertEquals(Optional.empty(), back.presentation());
        assertEquals(0, back.autoContinueTicks());
        assertEquals(Optional.empty(), back.highlight());
    }

    private static DialogPayloads.DialogView roundTrip(DialogPayloads.DialogView v) {
        RegistryAccess registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        DialogPayloads.DialogView.STREAM_CODEC.encode(buf, v);
        DialogPayloads.DialogView back = DialogPayloads.DialogView.STREAM_CODEC.decode(buf);
        assertEquals(0, buf.readableBytes(), "decode must consume exactly what encode wrote");
        return back;
    }
}
