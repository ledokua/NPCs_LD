package net.ledok.npcsld.client.dialog;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.client.resources.metadata.animation.AnimationFrame;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The parts of inline images that need no game client: texture facts, frame timing and glyph widths. */
class InlineImagesTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void pngHeaderGivesTheSize() throws IOException {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(48, 16, BufferedImage.TYPE_INT_ARGB), "png", png);
        assertArrayEquals(new int[] { 48, 16 }, InlineTextures.pngSize(new ByteArrayInputStream(png.toByteArray())));
        assertNull(InlineTextures.pngSize(new ByteArrayInputStream("GIF89a, certainly not a PNG".getBytes(StandardCharsets.US_ASCII))));
        assertNull(InlineTextures.pngSize(new ByteArrayInputStream(new byte[3])), "a truncated file is no PNG");
    }

    @Test
    void stillTextureIsOneFrame() {
        var info = InlineTextures.info(32, 16, null);
        assertFalse(info.animated());
        assertEquals(2f, info.aspect());
        assertArrayEquals(new float[] { 0, 0, 1, 1 }, info.uv(info.frameAt(123_456)));
    }

    @Test
    void animatedTexturePlaysItsFramesWithTheirTimes() {
        // A 16×48 strip of three square frames, two ticks (100 ms) each.
        var strip = InlineTextures.info(16, 48, new AnimationMetadataSection(List.of(), -1, -1, 2, false));
        assertEquals(3, strip.frameCount());
        assertEquals(1f, strip.aspect());
        assertEquals(0, strip.frameAt(0));
        assertEquals(1, strip.frameAt(100));
        assertEquals(2, strip.frameAt(250));
        assertEquals(0, strip.frameAt(300), "and loops");
        assertArrayEquals(new float[] { 0, 1 / 3f, 1, 2 / 3f }, strip.uv(1), 1e-6f);

        // Listed frames play in their order with their own times (else the default); an index past the grid is skipped.
        var listed = InlineTextures.info(16, 48, new AnimationMetadataSection(
                List.of(new AnimationFrame(2, 1), new AnimationFrame(0), new AnimationFrame(7, 5)), -1, -1, 4, false));
        assertArrayEquals(new int[] { 2, 0 }, listed.frames());
        assertArrayEquals(new long[] { 50, 250 }, listed.frameEndsMs());
    }

    @Test
    void hugeFrameTimesDoNotWrapTheLoop() {
        // Two frames of 2^30 ticks: in int milliseconds the loop length wraps to exactly 0, a modulo by zero per frame.
        long frameMs = 1073741824L * 50;
        var huge = InlineTextures.info(16, 32, new AnimationMetadataSection(List.of(), -1, -1, 1073741824, false));
        assertEquals(2 * frameMs, huge.frameEndsMs()[1]);
        assertEquals(0, huge.frameAt(0));
        assertEquals(1, huge.frameAt(frameMs));
        assertEquals(0, huge.frameAt(2 * frameMs));

        var longest = InlineTextures.info(16, 32, new AnimationMetadataSection(
                List.of(new AnimationFrame(0, Integer.MAX_VALUE), new AnimationFrame(1, Integer.MAX_VALUE)), -1, -1, 1, false));
        assertEquals(1, longest.frameAt(Integer.MAX_VALUE * 50L + 1));
    }

    @Test
    void imageGlyphWidthFollowsTheAspectWithinTheFontsGlyphs() {
        assertEquals(10, InlineIcons.imageAdvance(1f), "a square image is as wide as an item icon");
        assertEquals(18, InlineIcons.imageAdvance(2f));
        assertEquals(3, InlineIcons.imageAdvance(0.01f), "at least a pixel");
        assertEquals(InlineIcons.MAX_IMAGE_ADVANCE, InlineIcons.imageAdvance(100f), "very wide images are capped");
    }

    @Test
    void theFontHasAGlyphForEveryImageWidth() throws IOException {
        try (InputStream in = InlineImagesTest.class.getResourceAsStream("/assets/npcs_ld/font/inline.json")) {
            assertNotNull(in);
            JsonObject advances = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject()
                    .getAsJsonArray("providers").get(0).getAsJsonObject().getAsJsonObject("advances");
            assertEquals(10, advances.get("").getAsFloat(), "the item glyph");
            for (int n = 1; n <= InlineIcons.MAX_IMAGE_ADVANCE; n++) {
                assertEquals(n, advances.get(Character.toString(0xE100 + n)).getAsFloat(), "image glyph " + n);
            }
        }
    }
}
