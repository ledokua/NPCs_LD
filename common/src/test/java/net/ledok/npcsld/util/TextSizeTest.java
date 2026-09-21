package net.ledok.npcsld.util;

import net.ledok.npcsld.NpcsLd;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** The size carrier: its format, payloads, clamping, structural stripping and merging across {@code {t:}}. */
class TextSizeTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static final TextSize.Size H1 = new TextSize.Size(TextSize.Heading.H1, null);
    private static final TextSize.Size SUB = new TextSize.Size(TextSize.Heading.SUB, null);

    private static Style sized(TextSize.Size size) {
        return TextSize.with(Style.EMPTY, size);
    }

    @Test
    void carrierFormat() {
        assertEquals("npcs_ld:size|h1|", sized(H1).getInsertion());
        assertEquals("npcs_ld:size||1.5", sized(new TextSize.Size(null, "1.5")).getInsertion());
        assertEquals("npcs_ld:size|sub|2", sized(new TextSize.Size(TextSize.Heading.SUB, "2")).getInsertion());
        assertEquals(Optional.of(new TextSize.Size(TextSize.Heading.H3, "0.75")), TextSize.of(Style.EMPTY.withInsertion("npcs_ld:size|h3|0.75")));
        for (String bad : new String[] { "npcs_ld:size|h9|", "npcs_ld:size||", "npcs_ld:size||abc", "npcs_ld:size|h1", "shift-click text" }) {
            assertTrue(TextSize.of(Style.EMPTY.withInsertion(bad)).isEmpty(), bad);
        }
        assertTrue(TextSize.of(Style.EMPTY).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new TextSize.Size(null, null));
    }

    @Test
    void parsesAreCached() {
        Style style = Style.EMPTY.withInsertion("npcs_ld:size|h2|");
        assertSame(TextSize.of(style), TextSize.of(Style.EMPTY.withInsertion(new String("npcs_ld:size|h2|"))));
    }

    @Test
    void payloads() {
        Style both = TextSize.withPayload(sized(H1), "npcs_ld:inline|item");
        assertEquals("npcs_ld:size|h1|;npcs_ld:inline|item", both.getInsertion());
        assertEquals(Optional.of(H1), TextSize.of(both));
        assertEquals("npcs_ld:inline|item", TextSize.payload(both.getInsertion()));
        assertEquals("npcs_ld:inline|item", TextSize.with(both, null).getInsertion(), "clearing the carrier keeps the payload");
        assertEquals("npcs_ld:size||2;npcs_ld:inline|item", TextSize.with(both, new TextSize.Size(null, "2")).getInsertion());
        assertEquals("npcs_ld:inline|item", TextSize.withPayload(Style.EMPTY, "npcs_ld:inline|item").getInsertion(), "no carrier: just the payload");
        assertNull(TextSize.payload("npcs_ld:size|h1|"));
        assertNull(TextSize.payload(null));
        assertEquals("foreign", TextSize.payload("foreign"));
        assertNull(TextSize.with(sized(H1), null).getInsertion());
    }

    @Test
    void scalesClampAndMute() {
        assertEquals(2f, H1.scale());
        assertEquals(1.5f, new TextSize.Size(TextSize.Heading.H2, null).scale());
        assertEquals(1.25f, new TextSize.Size(TextSize.Heading.H3, null).scale());
        assertEquals(0.75f, SUB.scale());
        assertEquals(1.5f, new TextSize.Size(TextSize.Heading.H1, "1.5").scale(), "the span value wins over the heading");
        TextSize.Size big = new TextSize.Size(null, "9");
        assertEquals(TextSize.MAX, big.scale());
        assertTrue(big.outOfRange());
        TextSize.Size tiny = new TextSize.Size(null, "0.1");
        assertEquals(TextSize.MIN, tiny.scale());
        assertTrue(tiny.outOfRange());
        assertFalse(new TextSize.Size(null, "4").outOfRange());
        assertFalse(new TextSize.Size(null, "0.5").outOfRange());
        assertFalse(H1.outOfRange());
        assertTrue(SUB.muted());
        assertTrue(new TextSize.Size(TextSize.Heading.SUB, "2").muted(), "muting belongs to the heading");
        assertFalse(new TextSize.Size(null, "0.75").muted());
    }

    @Test
    void canonicalValues() {
        assertEquals("1.5", TextSize.canonicalValue("1.50"));
        assertEquals("2", TextSize.canonicalValue("2.0"));
        assertEquals("100", TextSize.canonicalValue("100"));
        assertEquals("0.75", TextSize.canonicalValue("0.750"));
        assertEquals("0", TextSize.canonicalValue("0.0"));
    }

    @Test
    void stripIsStructural() {
        Component plain = Component.literal("x").withStyle(s -> s.withBold(true));
        assertSame(plain, TextSize.strip(plain), "a text without carriers is the same instance");
        Component marker = Component.translatableWithFallback("some.key", "{t:some.key}");
        Component text = Component.empty()
                .append(marker)
                .append(Component.literal("big").setStyle(sized(H1).withBold(true)))
                .append(Component.literal("icon").setStyle(TextSize.withPayload(sized(SUB), "npcs_ld:inline|x")));
        assertTrue(TextSize.any(text));
        Component stripped = TextSize.strip(text);
        assertFalse(TextSize.any(stripped));
        assertSame(marker, stripped.getSiblings().get(0), "a carrier-free subtree is kept as it is");
        TranslatableContents t = assertInstanceOf(TranslatableContents.class, stripped.getSiblings().get(0).getContents());
        assertEquals("some.key", t.getKey());
        assertEquals("{t:some.key}", t.getFallback());
        assertEquals(Style.EMPTY.withBold(true), stripped.getSiblings().get(1).getStyle());
        assertEquals("npcs_ld:inline|x", stripped.getSiblings().get(2).getStyle().getInsertion(), "payloads are kept");
        assertEquals(text.getString(), stripped.getString());

        Component withArg = Component.translatable("chat.type.text", Component.literal("a").setStyle(sized(H1)), "b");
        Component strippedArg = TextSize.strip(withArg);
        TranslatableContents ta = assertInstanceOf(TranslatableContents.class, strippedArg.getContents());
        assertFalse(TextSize.any((Component) ta.getArgs()[0]), "component arguments are stripped too");
        assertEquals("b", ta.getArgs()[1]);
    }

    @Test
    void mergeAndSplice() {
        assertEquals(new TextSize.Size(TextSize.Heading.SUB, "2"), TextSize.merge(SUB, new TextSize.Size(null, "2")));
        assertEquals(new TextSize.Size(TextSize.Heading.H1, "1.5"), TextSize.merge(new TextSize.Size(null, "1.5"), H1));
        assertEquals(H1, TextSize.merge(null, H1));
        assertEquals(SUB, TextSize.merge(SUB, null));
        assertNull(TextSize.merge(null, null));

        // -# {t:x} with a value holding {size:2}: 2×, still muted.
        Component value = MarkdownText.parse("{size:2}a{/}");
        Component spliced = TextSize.splice(value, sized(SUB));
        assertEquals(Optional.of(new TextSize.Size(TextSize.Heading.SUB, "2")), TextSize.of(spliced.getSiblings().get(0).getStyle()));
        // {size:1.5}{t:greet}{/} with "# Hi": the explicit span value beats the heading.
        Component heading = TextSize.splice(MarkdownText.parse("# Hi"), sized(new TextSize.Size(null, "1.5")));
        assertEquals(Optional.of(new TextSize.Size(TextSize.Heading.H1, "1.5")), TextSize.of(heading.getSiblings().get(0).getStyle()));
        // A value without its own size simply inherits: unchanged.
        Component unsized = MarkdownText.parse("**plain**");
        assertSame(unsized, TextSize.splice(unsized, sized(SUB)));
        assertSame(value, TextSize.splice(value, Style.EMPTY), "no parent size: nothing to merge");
    }
}
