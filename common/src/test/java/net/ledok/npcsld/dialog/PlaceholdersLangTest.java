package net.ledok.npcsld.dialog;

import net.ledok.npcsld.NpcsLd;
import net.ledok.vectorlib.text.MarkdownText;
import net.ledok.npcsld.util.Placeholders;
import net.ledok.vectorlib.text.TextSize;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/** {@code {t:}} values are Markdown: spliced into the line's style, sizes merged, placeholders filled after parsing. */
class PlaceholdersLangTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static final UnaryOperator<String> PLAIN = s -> s.replace("{player}", "__Mr__Cool").replace("{npc}", "Bram");

    private static Function<String, Optional<Component>> lang(Map<String, String> values) {
        return key -> Optional.ofNullable(values.get(key)).map(MarkdownText::parse);
    }

    private static Component resolve(String line, Map<String, String> values) {
        return Placeholders.resolve(MarkdownText.parse(line), PLAIN, lang(values));
    }

    /** Visited runs with their effective styles. */
    private static List<Map.Entry<String, Style>> runs(Component c) {
        List<Map.Entry<String, Style>> out = new ArrayList<>();
        c.visit((style, str) -> {
            if (!str.isEmpty()) out.add(Map.entry(str, style));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    @Test
    void aValueInheritsTheRunItIsSplicedInto() {
        Component c = resolve("**{t:greet}**!", Map.of("greet", "Hi *there*"));
        var runs = runs(c);
        assertEquals("Hi there!", c.getString());
        assertEquals("Hi ", runs.get(0).getKey());
        assertTrue(runs.get(0).getValue().isBold());
        assertFalse(runs.get(0).getValue().isItalic());
        assertEquals("there", runs.get(1).getKey());
        assertTrue(runs.get(1).getValue().isBold() && runs.get(1).getValue().isItalic(), "bold from the line, italic from the value");
        assertFalse(runs.get(2).getValue().isBold());
    }

    @Test
    void oneKeyHoldsAWholeStyledLine() {
        Component c = resolve("{t:intro}", Map.of("intro", "Hi, I am {#ff8800}**{npc}**{/}"));
        assertEquals("Hi, I am Bram", c.getString());
        var bram = runs(c).get(1);
        assertEquals("Bram", bram.getKey());
        assertTrue(bram.getValue().isBold());
        assertEquals(0xff8800, bram.getValue().getColor().getValue());
    }

    @Test
    void sizesMergeAcrossTheSplice() {
        Component muted = resolve("-# {t:x}", Map.of("x", "{size:2}a{/}"));
        assertEquals(Optional.of(new TextSize.Size(TextSize.Heading.SUB, "2")), TextSize.of(runs(muted).get(0).getValue()),
                "-# keeps muting while the value's span sets the size");
        Component heading = resolve("{size:1.5}{t:greet}{/}", Map.of("greet", "# Hi"));
        assertEquals(Optional.of(new TextSize.Size(TextSize.Heading.H1, "1.5")), TextSize.of(runs(heading).get(0).getValue()));
        Component inherits = resolve("{size:1.5}{t:greet}{/}", Map.of("greet", "Hi"));
        assertEquals(Optional.of(new TextSize.Size(null, "1.5")), TextSize.of(runs(inherits).get(0).getValue()));
    }

    @Test
    void filledPlaceholdersAreNeverMarkdown() {
        Component line = resolve("Hi {player}", Map.of());
        assertEquals("Hi __Mr__Cool", line.getString());
        assertTrue(runs(line).stream().noneMatch(r -> r.getValue().isUnderlined()));
        Component value = resolve("{t:greet}", Map.of("greet", "Hi {player}"));
        assertEquals("Hi __Mr__Cool", value.getString(), "placeholders inside a value are filled too");
        assertTrue(runs(value).stream().noneMatch(r -> r.getValue().isUnderlined()));
    }

    @Test
    void escapedBracesStayLiteral() {
        assertEquals("write {player} to greet", resolve("write \\{player} to greet", Map.of()).getString());
        assertEquals("write {player}", resolve("{t:help}", Map.of("help", "write \\{player}")).getString());
        assertEquals("{t:greet}", resolve("\\{t:greet}", Map.of("greet", "Hi")).getString(), "an escaped key is not looked up");
    }

    @Test
    void anUnknownKeyBecomesAMarker() {
        Component c = resolve("**{t:missing.key}**", Map.of());
        List<Component> found = new ArrayList<>();
        collect(c, found);
        assertEquals(1, found.size());
        TranslatableContents t = (TranslatableContents) found.get(0).getContents();
        assertEquals("missing.key", t.getKey());
        assertEquals("{t:missing.key}", t.getFallback());
        assertTrue(Placeholders.isLangMarker(t));
        assertEquals("{t:missing.key}", c.getString(), "shown as written when no side knows it");
        assertFalse(Placeholders.isLangMarker((TranslatableContents) Component.translatableWithFallback("k", "k").getContents()));
        assertFalse(Placeholders.isLangMarker((TranslatableContents) Component.translatableWithFallback("k", "{t:other}").getContents()));
        assertFalse(Placeholders.isLangMarker((TranslatableContents) Component.translatable("npcs_ld.dialog.continue").getContents()));
    }

    private static void collect(Component c, List<Component> out) {
        if (c.getContents() instanceof TranslatableContents) out.add(c);
        for (Component sib : c.getSiblings()) collect(sib, out);
    }

    @Test
    void commandStringsGetPlainValues() {
        // Placeholders.apply(String, …) runs each {t:} value through MarkdownText.plain before filling it in.
        assertEquals("Hi there, Bram", MarkdownText.plain("**Hi** {#ff0000}there{/}, *Bram*"));
        assertEquals("Title\n# not a heading", MarkdownText.plain("# Title\n\\# not a heading"));
    }
}
