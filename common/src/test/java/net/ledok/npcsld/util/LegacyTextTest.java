package net.ledok.npcsld.util;

import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LegacyTextTest {
    @BeforeAll
    static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }

    @Test
    void parsesCodesAndNewlines() {
        Component c = LegacyText.toComponent("&6Hello &lworld&r\nplain &#FF0080pink");
        assertEquals("Hello world\nplain pink", c.getString());
        Component bold = c.getSiblings().get(1);
        assertTrue(bold.getStyle().isBold());
        assertEquals(ChatFormatting.GOLD.getColor(), bold.getStyle().getColor().getValue());
        assertEquals(0xFF0080, c.getSiblings().get(3).getStyle().getColor().getValue());
    }

    @Test
    void roundTripIsStable() {
        String src = "&6Hello &lworld&r plain &#FF0080pink &nunder";
        String once = LegacyText.toLegacy(LegacyText.toComponent(src)).orElseThrow();
        String twice = LegacyText.toLegacy(LegacyText.toComponent(once)).orElseThrow();
        assertEquals(once, twice);
        assertEquals(LegacyText.toComponent(src).getString(), LegacyText.toComponent(once).getString());
    }

    @Test
    void plainStaysPlain() {
        assertEquals("just text", LegacyText.toLegacy(Component.literal("just text")).orElseThrow());
        assertTrue(LegacyText.toComponent("just text").getSiblings().isEmpty());
        assertTrue(LegacyText.toLegacy(Component.translatable("some.key")).isEmpty());
    }
}
