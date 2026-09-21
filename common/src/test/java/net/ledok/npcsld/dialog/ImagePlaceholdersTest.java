package net.ledok.npcsld.dialog;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.action.MessageAction;
import net.ledok.npcsld.dialog.node.ActionNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.ledok.npcsld.util.ImagePlaceholders;
import net.ledok.npcsld.util.PlaceholderArgs;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.regex.Matcher;

import static org.junit.jupiter.api.Assertions.*;

class ImagePlaceholdersTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static ImagePlaceholders.Ref first(String s) {
        Matcher m = ImagePlaceholders.PATTERN.matcher(s);
        assertTrue(m.find(), s);
        return ImagePlaceholders.parse(m).orElseThrow();
    }

    private static ResourceLocation rl(String s) {
        return ResourceLocation.parse(s);
    }

    private static List<String> problems(String text, boolean chat) {
        return problems(text, chat ? PlaceholderArgs.Surface.CHAT : PlaceholderArgs.Surface.BLOCKS);
    }

    private static List<String> problems(String text, PlaceholderArgs.Surface surface) {
        return ImagePlaceholders.problems(Component.literal(text), surface);
    }

    @Test
    void texturePathMayLeaveOutFolderAndExtension() {
        ResourceLocation sword = rl("minecraft:textures/item/diamond_sword.png");
        assertEquals(sword, first("{image:minecraft:item/diamond_sword}").texture());
        assertEquals(sword, first("{image:minecraft:textures/item/diamond_sword.png}").texture());
        assertEquals(sword, first("{image:item/diamond_sword}").texture(), "a bare path is minecraft's");
        assertEquals("minecraft:item/diamond_sword", ImagePlaceholders.shortForm(sword));
        for (String full : List.of("minecraft:textures/item/apple.png", "fe:textures/gui/icons/skull.png",
                "fe:textures/textures/odd.png", "fe:textures/twice.png.png")) {
            assertEquals(rl(full), first("{image:" + ImagePlaceholders.shortForm(rl(full)) + "}").texture(),
                    "the short form names the same file: " + full);
        }
    }

    @Test
    void argumentsAreRecognizedByShapeAndImagesHaveNoCount() {
        var ref = first("{image:minecraft:item/apple|center|64x32}");
        assertEquals(new PlaceholderArgs.Size(64, 32), ref.size().orElseThrow());
        assertEquals("center", ref.position().orElseThrow());
        assertTrue(ref.block());
        assertFalse(first("{image:minecraft:item/apple}").block());
        assertEquals(List.of("x12"), first("{image:minecraft:item/apple|x12}").unknownArgs());
        assertEquals(List.of("light8"), first("{image:minecraft:item/apple|light8}").unknownArgs(), "pictures are not lit");
    }

    @Test
    void problemsCoverPathsArgumentsAndMalformedPlaceholders() {
        assertTrue(problems("Look {image:minecraft:item/apple}!", false).isEmpty());
        assertTrue(problems("{image:Minecraft:Item/Apple}", false).stream().anyMatch(p -> p.contains("not a valid texture path")));
        assertTrue(problems("{image:minecraft:item/apple|big}", false).stream().anyMatch(p -> p.contains("unknown argument 'big'")));
        assertTrue(problems("{image:minecraft:item/apple|64x64}", false).isEmpty(), "a sized image is a block in wrapped dialog text");
        assertTrue(problems("{image:minecraft:item/apple|64x64}", PlaceholderArgs.Surface.LINE).stream().anyMatch(p -> p.contains("drawn inline")),
                "one-line text draws it inline");
        assertTrue(problems("look {image:minecraft:item/apple", false).stream().anyMatch(p -> p.contains("malformed")));
        assertEquals(1, problems("{image:minecraft:item/apple} {image:minecraft:item/apple}", true).size(),
                "one message per distinct mistake");
        assertTrue(problems("{image:minecraft:item/apple}", true).get(0).contains("cannot show images"));
    }

    @Test
    void validatorWarnsAboutImagesOnlyWhereTheyCannotShow() {
        DialogGraph g = DialogGraph.builder()
                .node(DialogNode.of("a", Component.literal("Look {image:minecraft:item/apple}")))
                .node(OptionNode.of("o", Component.literal("An {image:minecraft:item/apple|huge}?")))
                .node(ActionNode.ofActions(GraphNode.Common.of("m"),
                        List.of(new MessageAction(Component.literal("Look {image:minecraft:item/apple}"), MessageAction.Display.CHAT))))
                .entry("a")
                .edge("a", PortDef.OPTIONS, "o", PortDef.IN)
                .edge("o", PortDef.NEXT, "m", PortDef.IN)
                .build();
        var problems = GraphValidator.validate(g);
        assertTrue(problems.stream().noneMatch(p -> "a".equals(p.nodeId()) && p.message().contains("image")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> "o".equals(p.nodeId()) && p.message().contains("unknown argument 'huge'")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> "m".equals(p.nodeId()) && p.severity() == GraphValidator.Severity.WARNING
                && p.message().contains("cannot show images")), problems.toString());
    }
}
