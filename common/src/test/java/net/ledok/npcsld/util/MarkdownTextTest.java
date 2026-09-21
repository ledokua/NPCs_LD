package net.ledok.npcsld.util;

import net.ledok.npcsld.NpcsLd;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** The Markdown grammar (plan section A.2), the canonical serializer (D) and their invariants. */
class MarkdownTextTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    /** {@code "text"[B,I,U,S,O,c=#rrggbb,s=value,h=H1]} per visited run, space-separated. */
    static String describe(Component c) {
        List<String> runs = new ArrayList<>();
        c.visit((style, str) -> {
            if (str.isEmpty()) return Optional.empty();
            List<String> attrs = new ArrayList<>();
            if (style.isBold()) attrs.add("B");
            if (style.isItalic()) attrs.add("I");
            if (style.isUnderlined()) attrs.add("U");
            if (style.isStrikethrough()) attrs.add("S");
            if (style.isObfuscated()) attrs.add("O");
            if (style.getColor() != null) attrs.add(String.format("c=#%06x", style.getColor().getValue()));
            TextSize.of(style).ifPresent(sz -> {
                if (sz.value() != null) attrs.add("s=" + sz.value());
                if (sz.heading() != null) attrs.add("h=" + sz.heading());
            });
            runs.add("\"" + str + "\"" + (attrs.isEmpty() ? "" : "[" + String.join(",", attrs) + "]"));
            return Optional.empty();
        }, Style.EMPTY);
        return String.join(" ", runs);
    }

    private static void runs(String input, String expected) {
        Component c = MarkdownText.parse(input);
        assertEquals(expected, describe(c), () -> "parse(" + input + ")");
        assertShape(c);
    }

    /** The whole result is one unstyled literal, with no root. */
    private static void lit(String input, String text) {
        Component c = MarkdownText.parse(input);
        assertEquals(Component.literal(text), c, () -> "parse(" + input + ") should be the bare literal " + text);
    }

    private static void lit(String input) {
        lit(input, input);
    }

    /** Never empty literals, never nested children: an empty root with literal runs, or one bare literal. */
    private static void assertShape(Component c) {
        if (c.getSiblings().isEmpty()) return;
        assertEquals(PlainTextContents.EMPTY, c.getContents());
        assertEquals(Style.EMPTY, c.getStyle());
        for (Component sib : c.getSiblings()) {
            assertTrue(sib.getSiblings().isEmpty(), "nested children");
            assertTrue(sib.getContents() instanceof PlainTextContents.LiteralContents l && !l.text().isEmpty(), "empty literal");
        }
    }

    // ---------------------------------------------------------------- A.2

    @Test
    void plainAndEmpty() {
        assertEquals(Component.literal("Hi"), MarkdownText.parse("Hi"));                       // 1
        assertEquals(Component.empty(), MarkdownText.parse(""));                                // 2
    }

    @Test
    void emphasisBasics() {
        runs("**bold**", "\"bold\"[B]");                                                         // 3
        runs("*it*", "\"it\"[I]");
        runs("***bi***", "\"bi\"[B,I]");
        runs("__u__", "\"u\"[U]");                                                                // 4
        runs("~~s~~", "\"s\"[S]");
        runs("||o||", "\"o\"[O]");
    }

    @Test
    void nestingAndSplitting() {
        runs("**a *b* c**", "\"a \"[B] \"b\"[B,I] \" c\"[B]");                                  // 5
        runs("*a **b** c*", "\"a \"[I] \"b\"[B,I] \" c\"[I]");                                  // 6
        runs("***a** b*", "\"a\"[B,I] \" b\"[I]");                                               // 7
        runs("***x*", "\"**\" \"x\"[I]");                                                         // 8
        runs("**a *b** c*", "\"a *b\"[B] \" c*\"");                                              // 9
        runs("*a**b*", "\"a**b\"[I]");                                                            // 10
        runs("**a __b** c__", "\"a __b\"[B] \" c__\"");                                          // 11
        runs("__a **b** c__", "\"a \"[U] \"b\"[B,U] \" c\"[U]");                                // 12
        runs("**a**__b__", "\"a\"[B] \"b\"[U]");                                                  // 13
        runs("a**b**c", "\"a\" \"b\"[B] \"c\"");                                                  // 14
    }

    @Test
    void literalMarkers() {
        lit("snake_case_id");                                                                     // 15
        lit("x_x");
        lit("_it_");
        lit("___x___");
        lit("** not**");                                                                          // 16
        lit("**not **");
        lit("**unclosed");
        lit("~single~");
        lit("|pipe|");
        lit("****x****");
        runs("**Hi!**,", "\"Hi!\"[B] \",\"");                                                      // 17
        runs("(*see*)", "\"(\" \"see\"[I] \")\"");
    }

    @Test
    void starsPairLikeDiscord() {
        runs("2*3 and 4*5", "\"2\" \"3 and 4\"[I] \"5\"");
        lit("2\\*3 and 4\\*5", "2*3 and 4*5");
    }

    @Test
    void escapes() {
        lit("\\*\\*x\\*\\*", "**x**");                                                              // 18
        runs("\\\\**x**", "\"\\\" \"x\"[B]");
        lit("C:\\dir");
        lit("\\_\\~\\|\\#", "_~|#");
        lit("end\\", "end\\");
    }

    @Test
    void sectionCodesAreStripped() {
        lit("§cRed §lbold§r", "Red bold");
        runs("**§cBold**", "\"Bold\"[B]");
        assertEquals("", MarkdownText.plain("§"));
        assertEquals("a", MarkdownText.plain("a§"));
        assertEquals("a\nb", MarkdownText.plain("a§\nb"));
        MarkdownText.Glyphs g = MarkdownText.glyphs("§ca*b*");
        assertEquals("ab", g.chars());
        assertEquals(2, g.start()[0]);
        // Markdown can't write one, so the codec keeps such a text as a component object — whose codes go too.
        assertEquals(Optional.empty(), MarkdownText.serialize(Component.literal("§cRed")));
        Component decoded = MarkdownText.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE,
                com.google.gson.JsonParser.parseString("{\"text\":\"§cRed\",\"extra\":[\"§l**!**\"]}")).getOrThrow();
        assertEquals("Red**!**", decoded.getString());
    }

    @Test
    void placeholdersAreOpaque() {
        runs("**{player}**", "\"{player}\"[B]");                                                  // 19
        lit("{image:a__b__c}");                                                                   // 20
        lit("{t:a**b}");
        lit("**{t:a**b}");                                                                        // 21
        lit("{item:#minecraft:logs|x12}");
        lit("{player_head|32x32}");
        lit("{npc_head|32x32|left}");
    }

    @Test
    void colorAndSizeSpans() {
        runs("{#FF8800}**Bram**{/}", "\"Bram\"[B,c=#ff8800]");                                    // 22
        runs("{#ff8800}a {size:2}b{/} c{/}", "\"a \"[c=#ff8800] \"b\"[c=#ff8800,s=2] \" c\"[c=#ff8800]"); // 23
        runs("{size:2}{#f00000}a{/}b{/}", "\"a\"[c=#f00000,s=2] \"b\"[s=2]");                    // 24
        lit("{#bad}x");                                                                           // 25
        lit("{#ff88}x{/}");
        lit("{#ff8800}x");                                                                        // 26
        lit("x{/}");                                                                              // 27
        assertEquals(Component.empty(), MarkdownText.parse("{#ff0000}{/}"));                     // 28
        lit("{size:big}x{/}");                                                                    // 29
        lit("{size:.5}x{/}");
        runs("{size:9}x{/}", "\"x\"[s=9]");                                                       // 30
        runs("{size:100}x{/}", "\"x\"[s=100]");
        runs("{size:1.50}x{/}", "\"x\"[s=1.5]");
        runs("{size:2.0}x{/}", "\"x\"[s=2]");
        lit("**a\nb**");                                                                          // 31
    }

    @Test
    void headings() {
        runs("# Title", "\"Title\"[h=H1]");                                                       // 32
        runs("#  Title", "\" Title\"[h=H1]");
        runs("### Small", "\"Small\"[h=H3]");
        for (String s : List.of("#Title", "#1 fan", "C# rocks", " # x", "#### x", "- # x", "{item:#minecraft:logs}")) lit(s); // 33
        lit("\\# x", "# x");
        runs("## a **b**\nbody", "\"a \"[h=H2] \"b\"[B,h=H2] \"\nbody\"");                      // 34
        runs("-# small", "\"small\"[h=SUB]");                                                     // 35
        runs("# {#f00000}red\nnext{/}", "\"red\"[c=#f00000,h=H1] \"\n\" \"next\"[c=#f00000]");    // 36
        runs("{#f00000}# x{/}", "\"# x\"[c=#f00000]");                                            // 37
        assertEquals(Component.empty(), MarkdownText.parse("# "));                               // 38
        lit("# \nx", "\nx");
        runs("# {size:1.5}x{/}", "\"x\"[s=1.5,h=H1]");                                           // 39
        runs("line\n# Head\nline", "\"line\n\" \"Head\"[h=H1] \"\nline\"");
        assertEquals(1.5f, TextSize.of(MarkdownText.parse("# {size:1.5}x{/}").getSiblings().isEmpty()
                ? MarkdownText.parse("# {size:1.5}x{/}").getStyle()
                : MarkdownText.parse("# {size:1.5}x{/}").getSiblings().get(0).getStyle()).orElseThrow().scale(), "the span wins for scale");
    }

    @Test
    void newlinesScriptsAndBraces() {
        lit("a\r\nb", "a\nb");                                                                    // 40
        lit("a\rb", "a\nb");
        runs("**Привіт**, {npc}", "\"Привіт\"[B] \", {npc}\"");                                  // 41
        runs("**{#ff0000} a{/}**", "\"**\" \" a\"[c=#ff0000] \"**\"");                            // 42
        runs("{#ff0000}**a {/}**", "\"**a \"[c=#ff0000] \"**\"");
        runs("**a {/}**", "\"a {/}\"[B]");
        runs("**{#ff0000}a{/}**", "\"a\"[B,c=#ff0000]");
        Component escaped = MarkdownText.parse("\\{player}");                                    // 43
        assertEquals("\"{\" \"player}\"", describe(escaped));
        assertEquals(2, escaped.getSiblings().size(), "an escaped brace is a node of its own");
        runs("{**player**}", "\"{\" \"player\"[B] \"}\"");                                        // 44
        runs("# Їжак", "\"Їжак\"[h=H1]");                                                         // 45
        assertEquals(3, MarkdownText.parse("\\{\\{x").getSiblings().size(), "escaped braces never merge");
    }

    @Test
    void unsetFlagsStayNull() {
        Component c = MarkdownText.parse("**a**");
        assertEquals(1, c.getSiblings().size());
        assertEquals(Style.EMPTY.withBold(true), c.getSiblings().get(0).getStyle(),
                "only bold is set, so the run inherits the rest when spliced");
    }

    @Test
    void emphasisRanges() {
        assertEquals(List.of(new MarkdownText.Emphasis(MarkdownText.Flag.BOLD, 0, 2, 4, 6)), MarkdownText.emphasis("**hi**"));
        assertEquals(List.of(new MarkdownText.Emphasis(MarkdownText.Flag.BOLD, 0, 2, 5, 7),
                        new MarkdownText.Emphasis(MarkdownText.Flag.ITALIC, 2, 3, 4, 5)),
                MarkdownText.emphasis("***a***"));
        assertEquals(List.of(new MarkdownText.Emphasis(MarkdownText.Flag.BOLD, 1, 3, 4, 6),
                        new MarkdownText.Emphasis(MarkdownText.Flag.ITALIC, 0, 1, 8, 9)),
                MarkdownText.emphasis("***a** b*"));
        assertEquals(List.of(new MarkdownText.Emphasis(MarkdownText.Flag.UNDERLINE, 9, 11, 12, 14)),
                MarkdownText.emphasis("{#ff0000}__x__{/}"));
        assertEquals(List.of(), MarkdownText.emphasis("x_x **a\nb**"));
    }

    // ---------------------------------------------------------------- D

    private static String canonical(String s) {
        return MarkdownText.serialize(MarkdownText.parse(s)).orElseThrow(() -> new AssertionError("no Markdown for " + s));
    }

    @Test
    void canonicalForm() {
        String[][] table = {
                { "**bold**", "**bold**" },
                { "***bi***", "***bi***" },
                { "__u__ ~~s~~ ||o||", "__u__ ~~s~~ ||o||" },
                { "**a *b* c**", "**a *b* c**" },
                { "*a **b** c*", "*a **b** c*" },
                { "***a** b*", "***a** b*" },
                { "***x*", "\\*\\**x*" },
                { "**a**__b__", "**a**__b__" },
                { "{#FF8800}**Bram**{/}", "{#ff8800}**Bram**{/}" },
                { "**{#ff8800}Bram{/}**", "{#ff8800}**Bram**{/}" },
                { "{#FF8800}**Bram** here\nand there{/}", "{#ff8800}**Bram** here{/}\n{#ff8800}and there{/}" },
                { "{#ff8800}a {size:2}b{/} c{/}", "{#ff8800}a {/}{size:2}{#ff8800}b{/}{/}{#ff8800} c{/}" },
                { "{size:2}{#f00000}a{/}b{/}", "{size:2}{#f00000}a{/}b{/}" },
                { "{size:1.50}x{/}", "{size:1.5}x{/}" },
                { "# {size:1.5}x{/}", "# {size:1.5}x{/}" },
                { "## a **b**\nbody", "## a **b**\nbody" },
                { "-# small", "-# small" },
                { "# {#f00000}red\nnext{/}", "# {#f00000}red{/}\n{#f00000}next{/}" },
                { "{#f00000}# x{/}", "{#f00000}# x{/}" },
                { "**{#ff0000} a{/}**", "\\*\\*{#ff0000} a{/}\\*\\*" },
                { "**a {/}**", "**a \\{/}**" },
                { "5*3", "5\\*3" },
                { "a__b", "a\\_\\_b" },
                { "a||b ~~", "a\\|\\|b \\~\\~" },
                { "x_x", "x_x" },
                { "\\# not", "\\# not" },
                { "\\## not", "\\## not" },
                { "-\\# x", "-\\# x" },
                { "#1 fan", "#1 fan" },
                { "\\{#ff0000}", "\\{#ff0000}" },
                { "{#ff0000}", "\\{#ff0000}" },
                { "{/}", "\\{/}" },
                { "{size:2}", "\\{size:2}" },
                { "{size:big}", "{size:big}" },
                { "{item:a__b}", "{item:a__b}" },
                { "{t:a**b} {player}", "{t:a**b} {player}" },
                { "C:\\dir", "C:\\\\dir" },
                { "\\{player}", "\\{player}" },
                { "{**player**}", "\\{**player**}" },
                { "**{player}**", "**{player}**" },
                { "**Привіт**, {npc}", "**Привіт**, {npc}" },
                { "a\r\nb", "a\nb" },
                { "", "" },
        };
        for (String[] row : table) assertEquals(row[1], canonical(row[0]), () -> "canonical(" + row[0] + ")");
    }

    /** Every A.2 input: the canonical Markdown renders the same and is a fixed point. */
    @Test
    void roundTripInvariants() {
        List<String> inputs = List.of("Hi", "", "**bold**", "*it*", "***bi***", "__u__", "~~s~~", "||o||", "**a *b* c**",
                "*a **b** c*", "***a** b*", "***x*", "**a *b** c*", "*a**b*", "**a __b** c__", "__a **b** c__", "**a**__b__",
                "a**b**c", "snake_case_id", "x_x", "_it_", "___x___", "** not**", "**not **", "**unclosed", "**Hi!**,", "(*see*)",
                "\\*\\*x\\*\\*", "\\\\**x**", "C:\\dir", "**{player}**", "{image:a__b__c}", "{t:a**b}", "**{t:a**b}",
                "{#FF8800}**Bram**{/}", "{#ff8800}a {size:2}b{/} c{/}", "{size:2}{#f00000}a{/}b{/}", "{#bad}x", "{#ff88}x{/}",
                "{#ff8800}x", "x{/}", "{#ff0000}{/}", "{size:big}x{/}", "{size:.5}x{/}", "{size:9}x{/}", "{size:100}x{/}",
                "{size:1.50}x{/}", "**a\nb**", "# Title", "#  Title", "#Title", "#1 fan", "C# rocks", " # x", "\\# x", "#### x",
                "- # x", "## a **b**\nbody", "-# small", "# {#f00000}red\nnext{/}", "{#f00000}# x{/}", "# ", "# \nx",
                "# {size:1.5}x{/}", "a\r\nb", "**Привіт**, {npc}", "**{#ff0000} a{/}**", "{#ff0000}**a {/}**", "**a {/}**",
                "**{#ff0000}a{/}**", "\\{player}", "{**player**}", "# Їжак",
                "*{size:2}# **{/}***", "{#ff0000}||Я **{/}**||", "** {size:2} *{/}***");
        for (String s : inputs) checkRoundTrip(s);
    }

    private static void checkRoundTrip(String s) {
        Component parsed = MarkdownText.parse(s);
        String once = MarkdownText.serialize(parsed).orElseThrow(() -> new AssertionError("no Markdown for " + s));
        assertTrue(MarkdownText.sameRendering(MarkdownText.parse(once), parsed), () -> s + " → " + once + " renders differently");
        assertEquals(once, MarkdownText.serialize(MarkdownText.parse(once)).orElseThrow(), () -> "not idempotent: " + s + " → " + once);
    }

    @Test
    void inexpressibleComponents() {
        assertTrue(MarkdownText.serialize(Component.translatable("npcs_ld.option.yes")).isEmpty());
        assertTrue(MarkdownText.serialize(Component.keybind("key.inventory")).isEmpty());
        assertTrue(MarkdownText.serialize(Component.literal("x").withStyle(s -> s.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/x")))).isEmpty());
        assertTrue(MarkdownText.serialize(Component.literal("x").withStyle(s -> s.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("h"))))).isEmpty());
        assertTrue(MarkdownText.serialize(Component.literal("x").withStyle(s -> s.withFont(ResourceLocation.withDefaultNamespace("uniform")))).isEmpty());
        assertTrue(MarkdownText.serialize(Component.literal("x").withStyle(s -> s.withInsertion("shift-click me"))).isEmpty());
        assertTrue(MarkdownText.serialize(Component.literal("x").setStyle(TextSize.withPayload(TextSize.with(Style.EMPTY,
                new TextSize.Size(TextSize.Heading.H1, null)), "payload"))).isEmpty(), "a carrier with a payload");
        assertTrue(MarkdownText.serialize(Component.empty()
                .append(Component.literal("a").setStyle(TextSize.with(Style.EMPTY, new TextSize.Size(TextSize.Heading.H1, null))))
                .append(Component.literal("b"))).isEmpty(), "a heading on part of a line");
        assertTrue(MarkdownText.serialize(Component.literal(" a").withStyle(s -> s.withBold(true))).isEmpty(), "bold on a leading space");
        assertTrue(MarkdownText.serialize(Component.literal("a ").withStyle(s -> s.withItalic(true))).isEmpty(), "italic on a trailing space");
    }

    @Test
    void expressibleVanillaComponents() {
        assertEquals("{#ffaa00}Bram{/}", MarkdownText.serialize(Component.literal("Bram").withStyle(net.minecraft.ChatFormatting.GOLD)).orElseThrow(),
                "named colors are their RGB");
        assertEquals("plain", MarkdownText.serialize(Component.literal("plain").withStyle(s -> s.withBold(false))).orElseThrow(),
                "an explicit false is off");
        assertEquals("**a**b", MarkdownText.serialize(Component.literal("a").withStyle(s -> s.withBold(true)).append(Component.literal("b").withStyle(s -> s.withBold(false)))).orElseThrow());
        assertEquals("\\{player}", MarkdownText.serialize(Component.literal("{").append(Component.literal("player}"))).orElseThrow(),
                "a placeholder split across nodes is never filled, so it is written with an escaped brace");
    }

    // ---------------------------------------------------------------- fuzz

    private static final String[] ATOMS = { "a", " ", "*", "_", "~", "|", "\\", "{", "}", "#", "-", "\n",
            "{#ff0000}", "{/}", "{size:2}", "{player}", "Я" };

    @Test
    void fuzzParseSerialize() {
        Random random = new Random(20260915L);
        for (int k = 0; k < 10_000; k++) {
            StringBuilder sb = new StringBuilder();
            int len = random.nextInt(41);
            for (int i = 0; i < len; i++) sb.append(ATOMS[random.nextInt(ATOMS.length)]);
            String s = sb.toString();
            Component parsed = assertDoesNotThrow(() -> MarkdownText.parse(s), () -> "parse threw for " + s);
            checkRoundTrip(s);
            assertNotNull(parsed);
        }
    }

    @Test
    void fuzzEscape() {
        Random random = new Random(42L);
        for (int k = 0; k < 10_000; k++) {
            StringBuilder sb = new StringBuilder();
            int len = random.nextInt(41);
            for (int i = 0; i < len; i++) sb.append(ATOMS[random.nextInt(ATOMS.length)]);
            String s = sb.toString();
            String escaped = MarkdownText.escape(s);
            assertEquals(s, MarkdownText.parse(escaped).getString(), () -> "escape(" + s + ") = " + escaped);
        }
    }
}
