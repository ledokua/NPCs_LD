package net.ledok.npcsld.dialog;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.action.MessageAction;
import net.ledok.npcsld.dialog.node.ActionNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.ledok.npcsld.util.NpcHeadPlaceholders;
import net.ledok.npcsld.util.PlaceholderArgs;
import net.ledok.npcsld.util.Placeholders;
import net.ledok.npcsld.util.PlayerHeadPlaceholders;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;

import static org.junit.jupiter.api.Assertions.*;

/** {@code {npc_head}}: written, parsed and checked like {@code {player_head}}, and never touched by the server. */
class NpcHeadPlaceholdersTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static NpcHeadPlaceholders.Ref first(String s) {
        Matcher m = NpcHeadPlaceholders.PATTERN.matcher(s);
        assertTrue(m.find(), s);
        return NpcHeadPlaceholders.parse(m);
    }

    private static List<String> problems(String text, PlaceholderArgs.Surface surface) {
        return NpcHeadPlaceholders.problems(Component.literal(text), surface);
    }

    @Test
    void argumentsAreRecognizedByShapeAndHeadsHaveNoCountOrLight() {
        assertFalse(first("Hi {npc_head}!").block());
        var ref = first("{npc_head|left|32x16}");
        assertEquals(new PlaceholderArgs.Size(32, 16), ref.size().orElseThrow());
        assertEquals("left", ref.position().orElseThrow());
        assertTrue(ref.block());
        assertTrue(first("{npc_head|fit}").block(), "a position alone makes a block");
        assertEquals(List.of("x2", "light8"), first("{npc_head|x2|light8}").unknownArgs());
        assertEquals(List.of("Bram"), first("{npc_head|Bram}").unknownArgs(), "no id argument");
        assertFalse(NpcHeadPlaceholders.PATTERN.matcher("{npc_heads}").find(), "a longer name is not the placeholder");
        assertFalse(NpcHeadPlaceholders.PATTERN.matcher("{player_head}").find(), "the kinds don't match each other");
        assertFalse(PlayerHeadPlaceholders.PATTERN.matcher("{npc_head}").find());
    }

    @Test
    void problemsCoverSurfacesArgumentsAndMalformedPlaceholders() {
        assertTrue(problems("Hi {npc_head}!", PlaceholderArgs.Surface.BLOCKS).isEmpty());
        assertTrue(problems("Hi {npc_head}!", PlaceholderArgs.Surface.LINE).isEmpty(), "an inline head works on one line");
        assertTrue(problems("{npc_head|32x32|center}", PlaceholderArgs.Surface.BLOCKS).isEmpty(), "a block in wrapped dialog text");
        assertTrue(problems("{npc_head|32x32}", PlaceholderArgs.Surface.LINE).stream().anyMatch(p -> p.contains("drawn inline")));
        assertTrue(problems("{npc_head|light8}", PlaceholderArgs.Surface.BLOCKS).stream().anyMatch(p -> p.contains("unknown argument 'light8'")));
        assertTrue(problems("{npc_head|big}", PlaceholderArgs.Surface.LINE).stream().anyMatch(p -> p.contains("unknown argument 'big'")));
        List<String> malformed = problems("look {npc_head|32x32", PlaceholderArgs.Surface.BLOCKS);
        assertTrue(malformed.stream().anyMatch(p -> p.contains("{npc_head} placeholder is malformed")), malformed.toString());
        assertTrue(problems("{npc_heads} {npc_head_x} {player_head}", PlaceholderArgs.Surface.BLOCKS).isEmpty(), "other names are not NPC heads");
        assertTrue(PlayerHeadPlaceholders.problems(Component.literal("{npc_head|big}"), PlaceholderArgs.Surface.BLOCKS).isEmpty(),
                "the player's checks leave NPC heads alone");
        List<String> chat = problems("{npc_head} and {npc_head}", PlaceholderArgs.Surface.CHAT);
        assertEquals(1, chat.size(), "one message per distinct mistake");
        assertTrue(chat.get(0).contains("cannot show NPC heads"));
    }

    @Test
    void validatorWarnsAboutHeadsOnlyWhereTheyCannotShow() {
        DialogGraph g = DialogGraph.builder()
                .node(DialogNode.of("a", Component.literal("I am {npc}: {npc_head|32x32}")))
                .node(OptionNode.of("o", Component.literal("You {npc_head|left}?")))
                .node(ActionNode.ofActions(GraphNode.Common.of("m"),
                        List.of(new MessageAction(Component.literal("Hi {npc_head}"), MessageAction.Display.CHAT))))
                .entry("a")
                .edge("a", PortDef.OPTIONS, "o", PortDef.IN)
                .edge("o", PortDef.NEXT, "m", PortDef.IN)
                .build();
        var problems = GraphValidator.validate(g);
        assertTrue(problems.stream().noneMatch(p -> "a".equals(p.nodeId()) && p.message().contains("npc_head")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> "o".equals(p.nodeId()) && p.severity() == GraphValidator.Severity.WARNING
                && p.message().contains("drawn inline")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> "m".equals(p.nodeId()) && p.severity() == GraphValidator.Severity.WARNING
                && p.message().contains("cannot show NPC heads")), problems.toString());
    }

    @Test
    void theServerFillsNpcButLeavesNpcHeadAlone() {
        // The same literal replacements the server's apply makes, through the shared resolve (values of {t:} included).
        Component text = Component.literal("{npc} {npc_head} {npc_head|32x32|left} {t:greet}");
        Component resolved = Placeholders.resolve(text, s -> s.replace("{npc}", "Bram").replace("{npc_uuid}", "0"),
                key -> Optional.of(Component.literal("hello {npc_head}")));
        assertEquals("Bram {npc_head} {npc_head|32x32|left} hello {npc_head}", resolved.getString());
    }
}
