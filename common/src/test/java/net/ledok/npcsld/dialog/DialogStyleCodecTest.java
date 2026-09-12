package net.ledok.npcsld.dialog;

import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.client.dialog.DialogStyle;
import net.ledok.vectorlib.client.canvas.Anchor;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What the style editor writes must come back identical: it saves a whole resolved style, not a diff. */
class DialogStyleCodecTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void editedPlacementSurvivesSaveAndLoad() {
        DialogStyle edited = DialogStyle.FALLBACK
                .withPlacement(DialogStyle.Placement.DEFAULT
                        .withMode(DialogStyle.PlacementMode.SCREEN)
                        .withScreenAnchor(Anchor.CENTER_RIGHT)
                        .withOffset(-20, 0)
                        .withScale(1.25f)
                        .withNpcOffset(new Vec3(0, 2.6, 0))
                        .withWorldScale(0.03f))
                .withWidth(300)
                .withDimBackground(true);

        var json = DialogStyle.CODEC.encodeStart(JsonOps.INSTANCE, edited).getOrThrow();
        DialogStyle back = DialogStyle.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();

        assertEquals(Anchor.CENTER_RIGHT, back.placement().screenAnchor());
        assertEquals(-20f, back.placement().offsetX());
        assertEquals(0f, back.placement().offsetY());
        assertEquals(1.25f, back.placement().scale());
        assertEquals(2.6, back.placement().npcOffset().y, 1e-9);
        assertEquals(0.03f, back.placement().worldScale());
        assertEquals(300f, back.width());
        assertEquals(true, back.dimBackground());
        // Everything the editor does not touch rides along from the base untouched.
        assertEquals(DialogStyle.FALLBACK.options(), back.options());
        assertEquals(DialogStyle.FALLBACK.bubble(), back.bubble());
    }
}
