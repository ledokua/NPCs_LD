package net.ledok.npcsld.client.dialog;

import net.ledok.npcsld.util.TextSize;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.minecraft.network.chat.Style;

/**
 * Draws Markdown headings and {@code {size:}} spans at their size: registers VectorLib's run styler, which reads the
 * {@link TextSize} carrier on each glyph's style. Every wrapping TextNode surface (dialog body, speech bubbles, the
 * history log, the editor's previews) then lays sized runs out on a shared baseline, with taller lines. Subtext
 * ({@code -# }) is also muted: the node color blended {@value #SUBTEXT_MUTE} of the way toward grey.
 */
public final class TextSizes {
    private TextSizes() {}

    public static final float SUBTEXT_MUTE = 0.4f;

    public static void register() {
        TextNode.runStyler(new TextNode.RunStyler() {
            @Override
            public float scale(Style style) {
                return TextSize.of(style).map(TextSize.Size::scale).orElse(1f);
            }

            @Override
            public float mute(Style style) {
                return TextSize.of(style).filter(TextSize.Size::muted).isPresent() ? SUBTEXT_MUTE : 0f;
            }
        });
    }
}
