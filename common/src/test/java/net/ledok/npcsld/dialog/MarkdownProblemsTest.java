package net.ledok.npcsld.dialog;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.node.BubbleNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.ledok.vectorlib.text.MarkdownText;
import net.ledok.npcsld.util.PlaceholderArgs.Surface;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The validator's Markdown messages: stray and unclosed spans, malformed values, sizes out of range or on the wrong surface. */
class MarkdownProblemsTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static List<String> problems(String markdown, Surface surface) {
        return MarkdownText.problems(MarkdownText.parse(markdown), surface.sizeProblem());
    }

    @Test
    void spanMistakes() {
        assertEquals(List.of("{#ff8800}: this color span is never closed with {/} — it shows as written"), problems("{#ff8800}x", Surface.BLOCKS));
        assertEquals(List.of("{size:2}: this size span is never closed with {/} — it shows as written"), problems("{size:2}x", Surface.BLOCKS));
        assertEquals(List.of("a {/} closes nothing (no {#color} or {size:} span is open) — it shows as written"), problems("x{/} and {/}", Surface.BLOCKS),
                "each distinct message once");
        assertEquals(List.of("{#ff88}: a color needs 6 hex digits, like {#ff8800} — it shows as written"), problems("{#ff88}x", Surface.BLOCKS));
        assertEquals(List.of("{size:big}: a size is a plain number from 0.5 to 4, like {size:1.5} — it shows as written"), problems("{size:big}x", Surface.BLOCKS));
        assertEquals(List.of("{size:.5}: a size is a plain number from 0.5 to 4, like {size:1.5} — it shows as written"), problems("{size:.5}x", Surface.BLOCKS));
    }

    @Test
    void sizesOutOfRange() {
        assertEquals(List.of("{size:9}: sizes go from 0.5 to 4 — it is drawn at 4"), problems("{size:9}x{/}", Surface.BLOCKS));
        assertEquals(List.of("{size:0.1}: sizes go from 0.5 to 4 — it is drawn at 0.5"), problems("{size:0.1}x{/}", Surface.BLOCKS));
        assertEquals(List.of(), problems("{size:4}x{/} {size:0.5}y{/}", Surface.BLOCKS));
    }

    @Test
    void sizesPerSurface() {
        for (String sized : List.of("# Title", "-# small", "{size:1.5}x{/}")) {
            assertEquals(List.of(), problems(sized, Surface.BLOCKS), sized + " applies in dialog text and bubbles");
            assertEquals(List.of(Surface.LINE.sizeProblem()), problems(sized, Surface.LINE), sized);
            assertEquals(List.of(Surface.CHAT.sizeProblem()), problems(sized, Surface.CHAT), sized);
        }
        assertNull(Surface.BLOCKS.sizeProblem());
    }

    @Test
    void wellFormedTextHasNoProblems() {
        for (String ok : List.of("{#ffaa00}{player}! Found my carrots yet?{/}", "**Bram** *hi* __u__ ~~s~~ ||o||",
                "{item:#minecraft:logs|x12} and {t:some.key}", "5*3 and snake_case", "Привіт, {npc}", "")) {
            for (Surface surface : Surface.values()) assertEquals(List.of(), problems(ok, surface), ok + " on " + surface);
        }
        assertEquals(List.of(), MarkdownText.problems(Component.translatable("npcs_ld.option.yes"), Surface.LINE.sizeProblem()));
    }

    @Test
    void theValidatorReportsThemPerField() {
        DialogGraph graph = DialogGraph.builder()
                .node(DialogNode.of("line", MarkdownText.parse("# Big {size:9}huge{/}")))
                .node(OptionNode.of("opt", MarkdownText.parse("-# small print")))
                .node(new BubbleNode(net.ledok.npcsld.dialog.node.GraphNode.Common.of("bubble"), MarkdownText.parse("x{/}"), 0, 32f,
                        java.util.Optional.empty(), false))
                .edge("line", PortDef.OPTIONS, "opt", PortDef.IN)
                .entry("line")
                .build();
        List<GraphValidator.Problem> problems = GraphValidator.validate(graph);
        assertTrue(has(problems, "line", "{size:9}: sizes go from 0.5 to 4 — it is drawn at 4"), problems::toString);
        assertFalse(has(problems, "line", Surface.LINE.sizeProblem()), "a heading is fine in a line's body");
        assertTrue(has(problems, "opt", Surface.LINE.sizeProblem()), "subtext in an option is drawn normal size");
        assertTrue(has(problems, "bubble", "a {/} closes nothing (no {#color} or {size:} span is open) — it shows as written"));
        assertTrue(problems.stream().filter(p -> p.message().contains("{size:9}") || p.message().contains("{/}") || p.message().startsWith("headings"))
                .allMatch(p -> p.severity() == GraphValidator.Severity.WARNING), "Markdown mistakes are warnings");
    }

    private static boolean has(List<GraphValidator.Problem> problems, String nodeId, String message) {
        return problems.stream().anyMatch(p -> nodeId.equals(p.nodeId()) && p.message().equals(message));
    }
}
