package net.ledok.npcsld.client.dialog;

import net.ledok.npcsld.NpcsLd;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Sized placeholders as blocks: each on a line of its own, sized within the wrap width. */
class InlineBlocksTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static String glyph(int advance) {
        return Character.toString(0xE100 + advance);
    }

    private static String shown(String text, boolean blocks) {
        return InlineIcons.apply(Component.literal(text), blocks).getString();
    }

    @Test
    void aBlockGetsALineOfItsOwnWithoutBlankLines() {
        assertEquals("Look:\n" + glyph(32) + "\nand more", shown("Look:\n {item:minecraft:diamond|32x32} and more", true),
                "an existing break is reused and the spaces around the block go");
        assertEquals("Look:\n" + glyph(16) + "\ndone", shown("Look: {item:minecraft:diamond|center} done", true),
                "breaks are added where the text runs on; an unsized item block is a hotbar slot wide");
        assertEquals(glyph(32) + "\n" + glyph(1), shown("{item:minecraft:diamond|32x32}{item:minecraft:emerald|fit}", true),
                "two blocks in a row are split too; a fit block takes no width of its own");
        assertEquals("", shown("{item:minecraft:diamond|32x32}", false), "one-line text keeps every item inline");
        assertEquals("a {item:minecraft:nope|32x32} b", shown("a {item:minecraft:nope|32x32} b", true),
                "a block naming nothing stays as written, spaces and all");
    }

    @Test
    void thePlayerHeadIsOneSquareGlyphOrABlock() {
        String inline = shown("Hi {player_head}!", true);
        assertEquals("Hi " + glyph(10) + "!", inline, "a square glyph, as wide as an item icon: one character for the typewriter");
        assertEquals("Hi\n" + glyph(32) + "\nthere", shown("Hi {player_head|32x32} there", true));
        assertEquals("Hi\n" + glyph(16) + "\nthere", shown("Hi {player_head|left} there", true), "unsized, a hotbar slot big");
        assertEquals("Hi " + glyph(10) + " there", shown("Hi {player_head|32x32} there", false), "one-line text keeps it inline");
        assertEquals("{player_heads} {player_head", shown("{player_heads} {player_head", true), "anything else stays as written");
    }

    /** The insertion payload of every inline-font glyph in the text, in order. */
    private static java.util.List<String> payloads(net.minecraft.network.chat.Component shown) {
        java.util.List<String> out = new java.util.ArrayList<>();
        shown.visit((style, s) -> {
            if (InlineIcons.FONT.equals(style.getFont())) out.add(net.ledok.vectorlib.text.TextSize.payload(style.getInsertion()));
            return java.util.Optional.<Void>empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        return out;
    }

    @Test
    void theNpcHeadIsLaidOutLikeThePlayerHead() {
        var face = new InlineIcons.NpcFace(new net.ledok.npcsld.npc.SkinSource.Player("Notch"), net.ledok.npcsld.npc.ModelType.AUTO);
        java.util.function.BiFunction<String, Boolean, String> npc = (text, blocks) ->
                InlineIcons.apply(Component.literal(text), blocks, InlineIcons.DEFAULT_ITEM_LIGHT, face).getString();
        assertEquals("Hi " + glyph(10) + "!", npc.apply("Hi {npc_head}!", true));
        assertEquals("Hi\n" + glyph(32) + "\nthere", npc.apply("Hi {npc_head|32x32} there", true));
        assertEquals("Hi\n" + glyph(16) + "\nthere", npc.apply("Hi {npc_head|left} there", true), "unsized, a hotbar slot big");
        assertEquals("Hi " + glyph(10) + " there", npc.apply("Hi {npc_head|32x32} there", false), "one-line text keeps it inline");
        assertEquals("{npc_heads} {npc_head", npc.apply("{npc_heads} {npc_head", true), "anything else stays as written");
        assertEquals("Hi " + glyph(10) + "!", shown("Hi {npc_head}!", true), "no NPC known: still a head");
    }

    @Test
    void theNpcFaceRidesInTheGlyphAndSurvivesAnySkinText() {
        var sources = java.util.List.<net.ledok.npcsld.npc.SkinSource>of(
                net.ledok.npcsld.npc.SkinSource.Default.STEVE,
                new net.ledok.npcsld.npc.SkinSource.Default("alex"),
                new net.ledok.npcsld.npc.SkinSource.Player("Notch_2"),
                new net.ledok.npcsld.npc.SkinSource.Url("https://skins.example.com:8443/a b/skin.png?x=1&y=a|b;c:d%20e#f+g"));
        for (var source : sources) {
            for (var model : net.ledok.npcsld.npc.ModelType.values()) {
                var face = new InlineIcons.NpcFace(source, model);
                String token = InlineIcons.faceToken(face);
                assertFalse(token.contains("|") || token.contains(";") || token.contains("\n"), token);
                assertEquals(face, InlineIcons.parseFace(token), token);

                // Inline and as a block, in plain text and in a heading (whose glyphs carry a size before the payload).
                var inline = payloads(InlineIcons.apply(Component.literal("a {npc_head} b"), true, 8, face));
                assertEquals(java.util.List.of("npcs_ld:npc_head|" + token), inline);
                var block = payloads(InlineIcons.apply(net.ledok.vectorlib.text.MarkdownText.parse("# a {npc_head|32x32|left}"), true, 8, face));
                assertEquals(1, block.size(), block.toString());
                String[] parts = block.get(0).split("\\|");
                assertEquals(java.util.List.of("npcs_ld:block", "npc_head", token, "1", "32", "32", "left"), java.util.List.of(parts));
                assertEquals(face, InlineIcons.parseFace(parts[2]));
            }
        }
        assertEquals(java.util.List.of("npcs_ld:npc_head|" + InlineIcons.faceToken(InlineIcons.NpcFace.DEFAULT)),
                payloads(InlineIcons.apply(Component.literal("{npc_head}"), true)), "no NPC: the default face");
        assertEquals(java.util.List.of("npcs_ld:head"), payloads(InlineIcons.apply(Component.literal("{player_head}"), true, 8,
                InlineIcons.NpcFace.DEFAULT)), "the viewer's head carries no NPC");
        assertEquals(InlineIcons.NpcFace.DEFAULT, InlineIcons.parseFace("nonsense"));
        assertEquals(InlineIcons.NpcFace.DEFAULT, InlineIcons.parseFace("cape:auto:x"));
        assertEquals(InlineIcons.NpcFace.DEFAULT, InlineIcons.parseFace("url:auto:%zz"));
    }

    @Test
    void blocksFitTheWrapWidthKeepingTheirProportions() {
        assertArrayEquals(new float[] { 64, 32 }, InlineIcons.fitBlock(64, 32, false, 240));
        assertArrayEquals(new float[] { 240, 120 }, InlineIcons.fitBlock(64, 32, true, 240), "fit stretches across");
        assertArrayEquals(new float[] { 240, 80 }, InlineIcons.fitBlock(300, 100, false, 240), "too wide shrinks to fit");
        assertArrayEquals(new float[] { 300, 100 }, InlineIcons.fitBlock(300, 100, true, 0), "no wrap width, nothing to fit");
    }
}
