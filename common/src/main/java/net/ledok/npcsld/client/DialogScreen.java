package net.ledok.npcsld.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.ledok.npcsld.client.dialog.DialogPresentation;
import net.ledok.npcsld.client.dialog.DialogStyle;
import net.ledok.vectorlib.client.canvas.CanvasRenderContext;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.vectorlib.client.presentation.CanvasOverlay;
import net.ledok.vectorlib.client.presentation.Placement;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Blocking dialog: shown for the {@code screen} and {@code world_anchored} presentations, whether or not the
 * line has options. Captures mouse and keyboard; the canvas is drawn at the style's placement and hit-tested
 * at the same spot.
 * <p>
 * {@code in_world} never gets here — it is a non-blocking overlay so the player can keep moving (see
 * {@link ClientDialogState}) — which is why the placement switches below treat it as unreachable.
 */
public final class DialogScreen extends Screen {
    private DialogPresentation presentation;
    private Placement placement;
    private float[] drawnAt = { 0, 0 };
    /** The scrollable log of past lines is open on top of the dialog. */
    private boolean historyOpen;
    private int historyScroll;
    /** Enter, numpad Enter, Space and 1-9. */
    private static final int[] ANSWER_KEYS = { 257, 335, 32, 49, 50, 51, 52, 53, 54, 55, 56, 57 };
    private final HeldKeys held = new HeldKeys();

    public DialogScreen(DialogPresentation presentation, Placement placement) {
        super(Component.translatable("npcs_ld.dialog"));
        set(presentation, placement);
    }

    @Override
    protected void init() {
        addRenderableWidget(net.minecraft.client.gui.components.Button.builder(
                        Component.translatable("npcs_ld.dialog.history"),
                        b -> { historyOpen = !historyOpen; historyScroll = 0; })
                .bounds(width - 62, 6, 56, 16).build());
    }

    /** Swap in a new line without closing the screen. */
    public void set(DialogPresentation presentation, Placement placement) {
        this.presentation = presentation;
        this.placement = placement;
        long window = net.minecraft.client.Minecraft.getInstance().getWindow().getWindow();
        held.lineAppeared(key -> InputConstants.isKeyDown(window, key), ANSWER_KEYS);
    }

    @Override
    public void resize(net.minecraft.client.Minecraft mc, int w, int h) {
        super.resize(mc, w, h);
        // Dialogs are sized to the window (DialogPlacements.uiFactor); the placement baked that factor at
        // creation, so a GUI-scale change or window resize mid-line re-derives its scale here.
        float s = presentation.style().placement().scale() * net.ledok.npcsld.client.dialog.DialogPlacements.uiFactor();
        placement = switch (placement) {
            case Placement.Screen p -> p.scale(s);
            case Placement.WorldAnchored p -> p.scale(s);
            case Placement.InWorld p -> placement;
        };
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (presentation.style().dimBackground()) g.fill(0, 0, width, height, 0x60000000);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        net.ledok.npcsld.client.dialog.InlineIcons.beginFrame();
        presentation.tick(partialTick);
        ClientDialogState.tickAutoContinue();
        var canvas = presentation.canvas();
        switch (placement) {
            case Placement.Screen p -> {
                drawnAt = p.resolve(width, height, canvas.width(), canvas.height());
                canvas.renderHud(g, drawnAt[0], drawnAt[1], p.scale());
            }
            case Placement.WorldAnchored p -> {
                float[] at = CanvasOverlay.resolveWorldAnchored(canvas, p, width, height);
                // The NPC can leave the client mid-conversation — killed, teleported away, its chunk
                // unloaded — and then there is nothing to anchor to. Fall back to the style's screen spot:
                // a blocking screen drawing nothing is a trap, and leaving drawnAt stale would go on
                // hit-testing rows the player cannot see.
                if (at == null) at = fallbackAt(canvas, p.scale());
                drawnAt = at;
                canvas.renderHud(g, at[0], at[1], p.scale());
            }
            case Placement.InWorld p -> throw new IllegalStateException("in_world is never blocking");
        }
        if (historyOpen) {
            net.ledok.npcsld.client.dialog.InlineIcons.beginFrame(); // the log covers the dialog's icons
            renderHistory(g);
            // A block line half scrolled out of the log still records its whole icon: only the visible log counts.
            int mw = Math.min(300, width - 40), mh = Math.min(180, height - 60);
            int lx = (width - mw) / 2, ly = (height - mh) / 2;
            boolean inLog = mouseX >= lx && mouseX < lx + mw && mouseY >= ly && mouseY < ly + mh;
            net.ledok.npcsld.client.dialog.InlineIcons.renderTooltip(g, font,
                    inLog ? mouseX : Integer.MIN_VALUE, inLog ? mouseY : Integer.MIN_VALUE, historyNodes::contains);
            return;
        }
        updateHover(mouseX, mouseY);
        net.ledok.npcsld.client.dialog.InlineIcons.renderTooltip(g, font, mouseX, mouseY, node -> underPointer(node, mouseX, mouseY));
    }

    /** Whether {@code node} is what the pointer is over in the dialog canvas (icon tooltips). */
    private boolean underPointer(net.ledok.vectorlib.client.canvas.CanvasNode node, double mouseX, double mouseY) {
        float cx = (float) ((mouseX - drawnAt[0]) / scale());
        float cy = (float) ((mouseY - drawnAt[1]) / scale());
        var hit = presentation.canvas().pick(cx, cy);
        return hit != null && hit.path().contains(node);
    }

    // ---------------------------------------------------------------- history log

    /** The log's text nodes, oldest first: each entry's speaker (when it has one), then its line. */
    private final java.util.List<TextNode> historyNodes = new java.util.ArrayList<>();
    /** Per node: its height plus the gap below it, measured when the nodes were built. */
    private float[] historyHeights = new float[0];
    private float historyTotal;
    private int builtVersion = -1, builtWidth = -1;
    private @org.jetbrains.annotations.Nullable Object builtLanguage;
    private boolean builtUnicode, builtJapanese;

    /**
     * Rebuild the log's nodes and heights when a line was added, the log's width changed, or the language or font
     * options did — never per frame. A frame then only draws the visible nodes.
     */
    private void buildHistory(int inner) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        Object language = net.minecraft.locale.Language.getInstance();
        boolean unicode = mc.options.forceUnicodeFont().get(), japanese = mc.options.japaneseGlyphVariants().get();
        int version = ClientDialogState.historyVersion();
        if (version == builtVersion && inner == builtWidth && language == builtLanguage
                && unicode == builtUnicode && japanese == builtJapanese) {
            return;
        }
        builtVersion = version;
        builtWidth = inner;
        builtLanguage = language;
        builtUnicode = unicode;
        builtJapanese = japanese;
        historyNodes.clear();
        var heights = new java.util.ArrayList<Float>();
        for (ClientDialogState.HistoryLine h : ClientDialogState.history()) {
            if (!h.speaker().getString().isEmpty()) {
                TextNode speaker = TextNode.of(h.speaker().copy().withStyle(net.minecraft.ChatFormatting.GOLD))
                        .maxWidth(inner).color(0xFFFFFFFF).shadow(true);
                historyNodes.add(speaker);
                heights.add(speaker.height(font) + 1);
            }
            TextNode text = TextNode.of(h.text()).maxWidth(inner).color(0xFFFFFFFF).shadow(true);
            historyNodes.add(text);
            // A blank line's gap after each entry, as the log always had.
            heights.add(text.height(font) + 1 + font.lineHeight + 1);
        }
        historyHeights = new float[heights.size()];
        historyTotal = 0;
        for (int i = 0; i < historyHeights.length; i++) {
            historyHeights[i] = heights.get(i);
            historyTotal += historyHeights[i];
        }
    }

    private void renderHistory(GuiGraphics g) {
        int mw = Math.min(300, width - 40);
        int mh = Math.min(180, height - 60);
        int x = (width - mw) / 2, top = (height - mh) / 2;
        g.pose().pushPose();
        // Above the dialog's own item icons, which vanilla draws well in front of the surface they sit on.
        g.pose().translate(0, 0, net.ledok.vectorlib.client.canvas.VectorCanvas.POPUP_Z);
        renderHistoryPanel(g, x, top, mw, mh);
        g.pose().popPose();
    }

    private void renderHistoryPanel(GuiGraphics g, int x, int top, int mw, int mh) {
        g.fill(0, 0, width, height, 0x90000000);
        g.fill(x - 5, top - 5, x + mw + 5, top + mh + 5, 0xF0100010);
        g.renderOutline(x - 5, top - 5, mw + 10, mh + 10, 0xFF8A7A60);

        int inner = mw - 8;
        buildHistory(inner);
        // Lines are as tall as their text — headings, sizes, a picture or item on a line of its own: scrolling goes by pixels.
        int maxScroll = (int) Math.ceil(Math.max(0, historyTotal - (mh - 8)));
        historyScroll = net.minecraft.util.Mth.clamp(historyScroll, 0, maxScroll);
        // Scroll 0 pins the view to the newest lines at the bottom; scrolling walks back in time.
        float y = top + 4 - (maxScroll - historyScroll);
        g.enableScissor(x, top, x + mw, top + mh);
        CanvasRenderContext ctx = CanvasRenderContext.hud(g);
        for (int i = 0; i < historyNodes.size(); i++) {
            float h = historyHeights[i];
            if (y + h > top && y < top + mh) {
                TextNode node = historyNodes.get(i);
                node.at(x + 4, Math.round(y));
                node.render(ctx);
            }
            y += h;
        }
        ctx.flush(); // text and images are batched: drawn now, while the scissor still clips them to the log
        g.disableScissor();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        if (historyOpen) {
            historyScroll += (int) Math.signum(dy) * 3 * (font.lineHeight + 1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, dx, dy);
    }

    /** Where to draw a world-anchored canvas whose anchor has gone: the style's plain screen placement. */
    private float[] fallbackAt(VectorCanvas canvas, float scale) {
        DialogStyle.Placement sp = presentation.style().placement();
        return net.ledok.npcsld.client.dialog.DialogPlacements.screen(sp).scale(scale)
                .resolve(width, height, canvas.width(), canvas.height());
    }

    private float scale() {
        return switch (placement) {
            case Placement.Screen p -> p.scale();
            case Placement.WorldAnchored p -> p.scale();
            case Placement.InWorld p -> throw new IllegalStateException("in_world is never blocking");
        };
    }

    private int rowAt(double mouseX, double mouseY) {
        float cx = (float) ((mouseX - drawnAt[0]) / scale());
        float cy = (float) ((mouseY - drawnAt[1]) / scale());
        // The open animation lives on the canvas' own transform, so map through it — otherwise the first
        // few frames of every line hit-test where the panel is heading instead of where it is.
        float[] local = presentation.canvas().transform.toLocal(cx, cy);
        return presentation.rowAt(local[0], local[1]);
    }

    private void updateHover(double mouseX, double mouseY) {
        presentation.hover(rowAt(mouseX, mouseY));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true; // the history button
        if (historyOpen) { historyOpen = false; return true; }
        if (button != 0) return false;
        if (!presentation.fullyRevealed()) { presentation.revealAll(); return true; }
        int row = rowAt(mouseX, mouseY);
        if (row >= 0) return pick(row);
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (historyOpen && key == 256) { historyOpen = false; return true; } // Esc closes the log, not the dialog
        boolean ours = key == 257 || key == 335 || key == 32 || (key >= 49 && key <= 57);
        // Space is jump and 1-9 are hotbar slots: if this press ends the conversation, the key's repeats
        // must not reach vanilla as a fresh press the moment the screen is gone.
        if (ours) CanvasOverlay.swallowUntilReleased(key);
        // Repeats of a jump or a hotbar key held since before this line, or a line hidden behind the log: no answer.
        if (ours && (historyOpen || held.contains(key))) return true;
        if (key == 257 || key == 335 || key == 32) { // Enter / numpad Enter / Space
            if (!presentation.fullyRevealed()) { presentation.revealAll(); return true; }
            for (int i = 0; i < presentation.rows().size(); i++) {
                if (presentation.rows().get(i).optionIndex() == DialogPayloads.Choose.CONTINUE) return pick(i);
            }
            return true;
        }
        if (key >= 49 && key <= 57) { // 1-9 → nth row
            int n = key - 49;
            if (n < presentation.rows().size()) return pick(n);
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int key, int scanCode, int modifiers) {
        held.released(key);
        return super.keyReleased(key, scanCode, modifiers);
    }

    private boolean pick(int row) {
        ClientDialogState.pick(presentation, row);
        return true;
    }

    @Override
    public void onClose() {
        ClientDialogState.requestClose();
        super.onClose();
    }

    @Override
    public void removed() {
        // Vanilla tears a screen down through removed(), not onClose() — dying goes straight to the death
        // screen, and the session would otherwise stay open on the server for good. The decision is left to
        // the next frame so a level change, which rebuilds this screen from the next update, is not mistaken
        // for the player walking out.
        ClientDialogState.onScreenLost();
        super.removed();
    }

}
