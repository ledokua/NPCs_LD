package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.client.dialog.InlineTextures;
import net.ledok.npcsld.util.ImagePlaceholders;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.ImageNode;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.ledok.vectorlib.client.canvas.widget.VirtualList;
import net.ledok.vectorlib.client.canvas.widget.Widget;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The {@code {image:}} picker: every PNG under {@code textures/} in the client's resource packs, searchable, with the
 * hovered one previewed on the right. Picking inserts the short form, {@code minecraft:item/apple}.
 * <p>
 * A preview uploads its texture to the GPU. One that only the preview loaded is released again when the preview
 * moves on, so hovering down a list of thousands does not keep thousands in memory.
 */
final class TexturePicker {
    private TexturePicker() {}

    private record Row(ResourceLocation texture, String label, String search) {}

    private static final float PREVIEW_W = 132;
    /** The texture only the preview loaded, to release when it shows another (or the next picker opens). */
    private static @Nullable ResourceLocation previewLoaded;

    static void open(VectorCanvas canvas, Consumer<String> onPick) {
        releasePreview();
        float w = Math.min(480, canvas.width() - 40);
        float h = Math.min(300, canvas.height() - 40);
        CanvasGroup popup = new CanvasGroup();
        popup.at((canvas.width() - w) / 2, (canvas.height() - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of("Image").at(8, 8).color(0xFF7DF9FF).shadow(true));
        popup.add(Button.of(16, "✕", canvas::closeTopPopup).size(16, 16)).at(w - 22, 6);

        float listH = h - 72;
        Preview preview = new Preview(PREVIEW_W, listH);
        VirtualList<Row> list = new VirtualList<>(w - 16 - PREVIEW_W - 8, listH, 14, (r, index, rowW) ->
                new Button(rowW, 13, Component.literal(r.label()), () -> {
                    canvas.closeTopPopup();
                    releasePreview();
                    onPick.accept(r.label());
                }) {
                    @Override
                    public void onHoverChanged(boolean hovered) {
                        super.onHoverChanged(hovered);
                        if (hovered) preview.texture = r.texture();
                    }
                }.align(TextNode.Align.LEFT));
        list.emptyText(Component.literal("listing textures…"));
        TextNode count = TextNode.of("").align(TextNode.Align.RIGHT).color(0xFFB0B0B0).scale(0.75f);

        State state = new State();
        Runnable[] refill = new Runnable[1];
        TextField search = new TextField(w - 16, "", s -> refill[0].run());
        search.hint("search textures…");
        search.size(w - 16, 16);
        refill[0] = () -> {
            if (state.all == null) return;
            String[] terms = search.text().toLowerCase(Locale.ROOT).trim().split("\\s+");
            List<Row> shown = new ArrayList<>();
            for (Row r : state.all) if (matches(r.search(), terms)) shown.add(r);
            list.emptyText(Component.literal(state.all.isEmpty() ? "(no textures)" : "(no matches)"));
            list.items(shown);
            list.scrollTo(0);
            count.text(shown.size() + (shown.size() == 1 ? " texture" : " textures"));
        };

        popup.add(search).at(8, 24);
        popup.add(list).at(8, 44);
        popup.add(preview).at(w - 8 - PREVIEW_W, 44);
        popup.add(TextNode.of("§7From resource packs: players need the same pack to see it.").at(8, h - 19).scale(0.75f));
        popup.add(count).at(w - 8, h - 19);
        InlineTextures.list(textures -> {
            List<Row> rows = new ArrayList<>(textures.size());
            for (ResourceLocation t : textures) {
                String label = ImagePlaceholders.shortForm(t);
                rows.add(new Row(t, label, label.toLowerCase(Locale.ROOT)));
            }
            state.all = rows;
            refill[0].run();
        });
        canvas.pushPopup(null, popup);
        canvas.focus(search);
    }

    private static final class State {
        List<Row> all;
    }

    private static boolean matches(String lowerCandidate, String[] terms) {
        for (String term : terms) if (!term.isEmpty() && !lowerCandidate.contains(term)) return false;
        return true;
    }

    private static void releasePreview() {
        if (previewLoaded != null) {
            var textures = Minecraft.getInstance().getTextureManager();
            // A PNG that fails to decode is registered as the game's one shared missing texture: releasing it would
            // delete that for everything else that failed to load, leaving them black.
            var loaded = textures.getTexture(previewLoaded, null);
            if (loaded != null && loaded != net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getTexture()) {
                textures.release(previewLoaded);
            }
        }
        previewLoaded = null;
    }

    /** The hovered texture's first frame, fitted into the box, with its size underneath. */
    private static final class Preview extends Widget {
        private final float boxW, boxH;
        @Nullable ResourceLocation texture;

        Preview(float w, float h) {
            super(w, h);
            this.boxW = w;
            this.boxH = h;
            bind(() -> texture);
            pickable(false);
        }

        @Override
        protected void rebuild() {
            add(Shapes.rect(0, 0, boxW, boxH).fill(0xFF1A1D22));
            // Rebuilt before the old image draws again, so releasing here cannot be undone by a last frame of it.
            if (previewLoaded != null && !previewLoaded.equals(texture)) releasePreview();
            if (texture == null) {
                add(TextNode.of("hover a texture").at(6, 6).color(0xFF808080).scale(0.75f));
                return;
            }
            InlineTextures.Info info = InlineTextures.info(texture).orElse(null);
            if (info == null) {
                add(TextNode.of("§ccannot read this texture").at(6, 6).scale(0.75f));
                return;
            }
            if (previewLoaded == null && Minecraft.getInstance().getTextureManager().getTexture(texture, null) == null) {
                previewLoaded = texture;
            }
            float box = Math.min(boxW - 12, boxH - 36);
            float scale = Math.min(box / info.frameWidth(), box / info.frameHeight());
            if (scale >= 1) scale = (float) Math.floor(scale); // pixel art stays crisp at whole multiples
            float iw = info.frameWidth() * scale, ih = info.frameHeight() * scale;
            float ix = (boxW - iw) / 2, iy = 6 + (box - ih) / 2;
            add(Shapes.rect(ix - 1, iy - 1, iw + 2, ih + 2).fill(0xFF101216));
            add(new ImageNode(texture).textureSize(info.width(), info.height())
                    .region(0, 0, info.frameWidth(), info.frameHeight()).bounds(ix, iy, iw, ih));
            String size = info.frameWidth() + "×" + info.frameHeight()
                    + (info.animated() ? " · " + info.frameCount() + " frames" : "");
            add(TextNode.of(size).at(6, boxH - 16).color(0xFFB0B0B0).scale(0.75f));
        }
    }
}
