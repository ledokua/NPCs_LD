package net.ledok.npcsld.dialog;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.action.MessageAction;
import net.ledok.npcsld.dialog.node.ActionNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.ledok.npcsld.util.PlaceholderArgs;
import net.ledok.npcsld.util.PlayerHeadPlaceholders;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.regex.Matcher;

import static org.junit.jupiter.api.Assertions.*;

class PlayerHeadPlaceholdersTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static PlayerHeadPlaceholders.Ref first(String s) {
        Matcher m = PlayerHeadPlaceholders.PATTERN.matcher(s);
        assertTrue(m.find(), s);
        return PlayerHeadPlaceholders.parse(m);
    }

    private static List<String> problems(String text, PlaceholderArgs.Surface surface) {
        return PlayerHeadPlaceholders.problems(Component.literal(text), surface);
    }

    @Test
    void argumentsAreRecognizedByShapeAndHeadsHaveNoCountOrLight() {
        assertFalse(first("Hi {player_head}!").block());
        var ref = first("{player_head|left|32x16}");
        assertEquals(new PlaceholderArgs.Size(32, 16), ref.size().orElseThrow());
        assertEquals("left", ref.position().orElseThrow());
        assertTrue(ref.block());
        assertTrue(first("{player_head|fit}").block(), "a position alone makes a block");
        assertEquals(List.of("x2", "light8"), first("{player_head|x2|light8}").unknownArgs());
        assertFalse(PlayerHeadPlaceholders.PATTERN.matcher("{player_heads}").find(), "a longer name is not the placeholder");
    }

    @Test
    void problemsCoverSurfacesArgumentsAndMalformedPlaceholders() {
        assertTrue(problems("Hi {player_head}!", PlaceholderArgs.Surface.BLOCKS).isEmpty());
        assertTrue(problems("Hi {player_head}!", PlaceholderArgs.Surface.LINE).isEmpty(), "an inline head works on one line");
        assertTrue(problems("{player_head|32x32|center}", PlaceholderArgs.Surface.BLOCKS).isEmpty(), "a block in wrapped dialog text");
        assertTrue(problems("{player_head|32x32}", PlaceholderArgs.Surface.LINE).stream().anyMatch(p -> p.contains("drawn inline")));
        assertTrue(problems("{player_head|light8}", PlaceholderArgs.Surface.BLOCKS).stream().anyMatch(p -> p.contains("unknown argument 'light8'")));
        assertTrue(problems("{player_head|big}", PlaceholderArgs.Surface.LINE).stream().anyMatch(p -> p.contains("unknown argument 'big'")));
        assertTrue(problems("look {player_head|32x32", PlaceholderArgs.Surface.BLOCKS).stream().anyMatch(p -> p.contains("malformed")));
        assertTrue(problems("{player_heads} {player_head_x}", PlaceholderArgs.Surface.BLOCKS).isEmpty(), "other names are not heads");
        List<String> chat = problems("{player_head} and {player_head}", PlaceholderArgs.Surface.CHAT);
        assertEquals(1, chat.size(), "one message per distinct mistake");
        assertTrue(chat.get(0).contains("cannot show player heads"));
    }

    @Test
    void validatorWarnsAboutHeadsOnlyWhereTheyCannotShow() {
        DialogGraph g = DialogGraph.builder()
                .node(DialogNode.of("a", Component.literal("That's you: {player_head|32x32}")))
                .node(OptionNode.of("o", Component.literal("Me {player_head|left}?")))
                .node(ActionNode.ofActions(GraphNode.Common.of("m"),
                        List.of(new MessageAction(Component.literal("Hi {player_head}"), MessageAction.Display.CHAT))))
                .entry("a")
                .edge("a", PortDef.OPTIONS, "o", PortDef.IN)
                .edge("o", PortDef.NEXT, "m", PortDef.IN)
                .build();
        var problems = GraphValidator.validate(g);
        assertTrue(problems.stream().noneMatch(p -> "a".equals(p.nodeId()) && p.message().contains("player_head")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> "o".equals(p.nodeId()) && p.severity() == GraphValidator.Severity.WARNING
                && p.message().contains("drawn inline")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> "m".equals(p.nodeId()) && p.severity() == GraphValidator.Severity.WARNING
                && p.message().contains("cannot show player heads")), problems.toString());
    }
}
