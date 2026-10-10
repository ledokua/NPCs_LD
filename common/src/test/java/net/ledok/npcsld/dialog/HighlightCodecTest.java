package net.ledok.npcsld.dialog;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.condition.PartShownCondition;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** A dialog line's {@code highlight} and the {@code part_shown} condition: defaults, round trips, rejects. */
class HighlightCodecTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static final Codec<DialogNode> DIALOG = DialogNode.CODEC.codec();
    private static final Codec<PartShownCondition> PART = PartShownCondition.CODEC.codec();

    @Test
    void highlightIsOptionalAndRoundTrips() {
        DialogNode plain = DialogNode.of("line", Component.literal("Hi"));
        assertEquals(Optional.empty(), plain.highlight());
        var json = DIALOG.encodeStart(JsonOps.INSTANCE, plain).getOrThrow().getAsJsonObject();
        assertFalse(json.has("highlight"), "no highlight, no field: " + json);

        DialogNode lit = plain.withHighlight(Optional.of("eden_ld:hub/tabs"));
        var back = DIALOG.parse(JsonOps.INSTANCE, DIALOG.encodeStart(JsonOps.INSTANCE, lit).getOrThrow()).getOrThrow();
        assertEquals(Optional.of("eden_ld:hub/tabs"), back.highlight());
        assertEquals(Optional.of("eden_ld:hub/tabs"), back.withText(Component.literal("x")).highlight(), "with-methods keep it");
        assertEquals(Optional.empty(), lit.withHighlight(Optional.of("  ")).highlight(), "blank means none");
    }

    @Test
    void partShownNeedsAPart() {
        var ok = PART.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"part\": \"eden_ld:hub/page/mail\"}")).getOrThrow();
        assertEquals("eden_ld:hub/page/mail", ok.part());
        assertEquals(ok, PART.parse(JsonOps.INSTANCE, PART.encodeStart(JsonOps.INSTANCE, ok).getOrThrow()).getOrThrow());
        assertTrue(PART.parse(JsonOps.INSTANCE, JsonParser.parseString("{}")).error().isPresent());
        assertTrue(PART.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"part\": \" \"}")).error().isPresent());
    }
}
