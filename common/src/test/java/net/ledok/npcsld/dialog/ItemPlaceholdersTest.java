package net.ledok.npcsld.dialog;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.ledok.npcsld.util.ItemPlaceholders;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.regex.Matcher;

import static org.junit.jupiter.api.Assertions.*;

class ItemPlaceholdersTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static ItemPlaceholders.Ref first(String s) {
        Matcher m = ItemPlaceholders.PATTERN.matcher(s);
        assertTrue(m.find(), s);
        return ItemPlaceholders.parse(m).orElseThrow();
    }

    @Test
    void parsesIdAndCount() {
        Matcher m = ItemPlaceholders.PATTERN.matcher("bring {item:minecraft:carrot|x12} and {item:diamond}");
        assertTrue(m.find());
        var carrot = ItemPlaceholders.parse(m).orElseThrow();
        assertEquals(12, carrot.count());
        assertEquals(Items.CARROT, carrot.item().orElseThrow());
        assertTrue(m.find());
        var diamond = ItemPlaceholders.parse(m).orElseThrow();
        assertEquals(1, diamond.count());
        assertEquals(Items.DIAMOND, diamond.item().orElseThrow(), "a bare id defaults to minecraft:");
    }

    @Test
    void argumentsAreRecognizedByShapeInAnyOrder() {
        var a = first("{item:minecraft:carrot|x12|64x32|center}");
        var b = first("{item:minecraft:carrot|center|64x32|x12}");
        for (var ref : List.of(a, b)) {
            assertEquals(12, ref.count());
            assertEquals(new net.ledok.npcsld.util.PlaceholderArgs.Size(64, 32), ref.size().orElseThrow());
            assertEquals("center", ref.position().orElseThrow());
            assertTrue(ref.unknownArgs().isEmpty());
            assertTrue(ref.block());
        }
        assertEquals(List.of("big"), first("{item:minecraft:carrot|big|x2}").unknownArgs());
        assertFalse(first("{item:minecraft:carrot|x2}").block());
        assertEquals(12, first("{item:minecraft:carrot|light12|x2}").light().getAsInt());
        assertTrue(first("{item:minecraft:carrot}").light().isEmpty());
        assertEquals(List.of("light16"), first("{item:minecraft:carrot|light16}").unknownArgs(), "light levels go up to 15");
        assertTrue(ItemPlaceholders.problems(Component.literal("{item:minecraft:carrot|light4}")).isEmpty());
        assertTrue(ItemPlaceholders.problems(Component.literal("{item:minecraft:carrot|light4}"), true,
                net.ledok.npcsld.util.PlaceholderArgs.Surface.CHAT).stream().anyMatch(p -> p.contains("light level has no effect")));
    }

    @Test
    void problemsCoverIdsArgumentsAndMalformedPlaceholders() {
        Component text = Component.literal("{item:minecraft:diamond_sword} {item:minecraft:diamnd} {item:minecraft:diamnd}");
        assertEquals(List.of("{item:minecraft:diamnd}: there is no item 'minecraft:diamnd' — it will show as written"),
                ItemPlaceholders.problems(text), "one message per distinct mistake");

        assertTrue(ItemPlaceholders.problems(Component.literal("{item:minecraft:carrot|big}")).stream()
                .anyMatch(p -> p.contains("unknown argument 'big'")));
        assertTrue(ItemPlaceholders.problems(Component.literal("{item:minecraft:carrot|x12|64x64}")).isEmpty(),
                "a sized item is a block in wrapped dialog text");
        assertTrue(ItemPlaceholders.problems(Component.literal("{item:minecraft:carrot|x12|64x64}"), true,
                net.ledok.npcsld.util.PlaceholderArgs.Surface.LINE).stream().anyMatch(p -> p.contains("drawn inline")));
        assertTrue(ItemPlaceholders.problems(Component.literal("{item:minecraft:carrot|64x64}"), true,
                net.ledok.npcsld.util.PlaceholderArgs.Surface.CHAT).stream().anyMatch(p -> p.contains("no effect in chat")));
        assertTrue(ItemPlaceholders.problems(Component.literal("{item:Minecraft:Carrot}")).stream()
                .anyMatch(p -> p.contains("not a valid item id")));
        assertTrue(ItemPlaceholders.problems(Component.literal("take {item:minecraft:carrot")).stream()
                .anyMatch(p -> p.contains("malformed")));
        assertTrue(ItemPlaceholders.problems(Component.literal("take {item:minecraft:carrot|x3}")).isEmpty());
    }

    @Test
    void chatGetsHoverableItemName() {
        Component out = ItemPlaceholders.toChat(Component.literal("Find my {item:minecraft:diamond_sword|x2}!"));
        assertEquals("Find my [Diamond Sword] x2!", out.getString());
        boolean[] hover = { false };
        out.visit((style, s) -> {
            if (style.getHoverEvent() != null && style.getHoverEvent().getAction() == HoverEvent.Action.SHOW_ITEM) hover[0] = true;
            return java.util.Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        assertTrue(hover[0], "the item name carries the vanilla item hover");
        assertEquals("[Carrot] x3", ItemPlaceholders.toChat(Component.literal("{item:minecraft:carrot|64x64|x3}")).getString());
    }

    @Test
    void chatHoverStacksStayEncodable() {
        Component out = ItemPlaceholders.toChat(Component.literal("Bring {item:minecraft:cobblestone|x128}"));
        assertEquals("Bring [Cobblestone] x128", out.getString());
        // A hover stack above the item codec's 1..99 count range fails to encode, which disconnects on titles.
        var ops = net.minecraft.core.RegistryAccess.fromRegistryOfRegistries(net.minecraft.core.registries.BuiltInRegistries.REGISTRY)
                .createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
        assertTrue(net.minecraft.network.chat.ComponentSerialization.CODEC.encodeStart(ops, out).isSuccess(),
                "the component with its item hover must encode");
    }

    @Test
    void itemTagsParseResolveAndShowInChat() {
        var ref = first("{item:#minecraft:logs|x3}");
        assertTrue(ref.tag());
        assertEquals(net.minecraft.resources.ResourceLocation.withDefaultNamespace("logs"), ref.id());
        assertEquals(3, ref.count());
        assertEquals("#minecraft:logs", ref.written());
        assertTrue(ItemPlaceholders.problems(Component.literal("{item:#minecraft:logs}"), false).isEmpty(),
                "a datapack load validates before its tags are bound, and leaves tags unjudged");
        assertTrue(ItemPlaceholders.problems(Component.literal("{item:#minecraft:logs}")).stream().anyMatch(p -> p.contains("no item tag")),
                "otherwise an unknown or empty tag is reported");
        DialogGraph graph = DialogGraph.builder().node(DialogNode.of("a", Component.literal("Chop {item:#minecraft:logs}"))).entry("a").build();
        assertTrue(GraphValidator.validate(graph, 4, false).stream().noneMatch(p -> p.message().contains("item tag")));
        assertTrue(GraphValidator.validate(graph).stream().anyMatch(p -> p.message().contains("no item tag")));
        assertEquals("{item:#minecraft:logs}", ItemPlaceholders.toChat(Component.literal("{item:#minecraft:logs}")).getString(),
                "a tag with no items stays as written");

        var registry = (net.minecraft.core.MappedRegistry<net.minecraft.world.item.Item>) net.minecraft.core.registries.BuiltInRegistries.ITEM;
        try {
            registry.bindTags(java.util.Map.of(
                    net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, ref.id()),
                    List.<net.minecraft.core.Holder<net.minecraft.world.item.Item>>of(
                            Items.OAK_LOG.builtInRegistryHolder(), Items.SPRUCE_LOG.builtInRegistryHolder())));
            assertEquals(List.of(Items.OAK_LOG, Items.SPRUCE_LOG), ref.tagItems());

            Component chat = ItemPlaceholders.toChat(Component.literal("Chop {item:#minecraft:logs|x3}"));
            assertTrue(chat.getString().startsWith("Chop [") && chat.getString().endsWith("] x3"), chat.getString());
            var ops = net.minecraft.core.RegistryAccess.fromRegistryOfRegistries(net.minecraft.core.registries.BuiltInRegistries.REGISTRY)
                    .createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
            assertTrue(net.minecraft.network.chat.ComponentSerialization.CODEC.encodeStart(ops, chat).isSuccess());

            assertTrue(ItemPlaceholders.problems(Component.literal("{item:#minecraft:nope}")).stream()
                    .anyMatch(p -> p.contains("no item tag")), "once tags are loaded, an unknown tag is reported");

            // A /reload whose datapacks no longer define the tag: the registry keeps its old contents, but no item carries it.
            registry.bindTags(java.util.Map.of());
            assertTrue(ref.tagItems().isEmpty(), "a tag the reload dropped has no items");
            assertFalse(ref.resolves());
        } finally {
            registry.resetTags();
        }
    }

    @Test
    void unknownItemStaysAsWrittenInChat() {
        assertEquals("a {item:minecraft:nope} b",
                ItemPlaceholders.toChat(Component.literal("a {item:minecraft:nope} b")).getString());
    }

    @Test
    void validatorWarnsAboutItemMistakes() {
        DialogGraph g = DialogGraph.builder()
                .node(DialogNode.of("a", Component.literal("Take {item:minecraft:diamnd}")))
                .node(OptionNode.of("o", Component.literal("Here: {item:minecraft:emerald}")))
                .node(net.ledok.npcsld.dialog.node.ActionNode.ofActions(net.ledok.npcsld.dialog.node.GraphNode.Common.of("m"),
                        List.of(new net.ledok.npcsld.dialog.action.MessageAction(Component.literal("Got {item:minecraft:carrot|huge}"),
                                net.ledok.npcsld.dialog.action.MessageAction.Display.CHAT))))
                .node(new net.ledok.npcsld.dialog.node.WaitForNode(net.ledok.npcsld.dialog.node.GraphNode.Common.of("w"),
                        List.of(), net.ledok.npcsld.dialog.node.WaitForNode.Mode.ALL, 0, 0, true, "Mine {item:minecraft:nope}"))
                .entry("a")
                .edge("a", PortDef.OPTIONS, "o", PortDef.IN)
                .edge("o", PortDef.NEXT, "m", PortDef.IN)
                .build();
        var problems = GraphValidator.validate(g);
        assertTrue(problems.stream().anyMatch(p -> "w".equals(p.nodeId()) && p.message().contains("minecraft:nope")),
                "wait-for progress labels are checked too: " + problems);
        assertTrue(problems.stream().anyMatch(p -> "m".equals(p.nodeId()) && p.message().contains("unknown argument 'huge'")),
                "message action texts are checked too: " + problems);
        assertTrue(problems.stream().anyMatch(p -> p.severity() == GraphValidator.Severity.WARNING
                && "a".equals(p.nodeId()) && p.message().contains("minecraft:diamnd")), problems.toString());
        assertTrue(problems.stream().noneMatch(p -> "o".equals(p.nodeId()) && p.message().contains("item")), problems.toString());
    }
}
