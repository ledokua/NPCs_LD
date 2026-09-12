package net.ledok.npcsld.client;

import net.ledok.npcsld.client.dialog.DialogPresentation;
import net.ledok.npcsld.client.dialog.DialogStyle;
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
            renderHistory(g);
            return;
        }
        updateHover(mouseX, mouseY);
    }

    // ---------------------------------------------------------------- history log

    /** Wrapped history lines, newest at the end; rebuilt per frame (the log is small and capped). */
    private java.util.List<net.minecraft.util.FormattedCharSequence> historyLines(int innerWidth) {
        var lines = new java.util.ArrayList<net.minecraft.util.FormattedCharSequence>();
        for (ClientDialogState.HistoryLine h : ClientDialogState.history()) {
            if (!h.speaker().getString().isEmpty()) {
                lines.addAll(font.split(h.speaker().copy().withStyle(net.minecraft.ChatFormatting.GOLD), innerWidth));
            }
            lines.addAll(font.split(h.text(), innerWidth));
            lines.add(net.minecraft.util.FormattedCharSequence.EMPTY);
        }
        return lines;
    }

    private void renderHistory(GuiGraphics g) {
        int mw = Math.min(300, width - 40);
        int mh = Math.min(180, height - 60);
        int x = (width - mw) / 2, top = (height - mh) / 2;
        g.fill(0, 0, width, height, 0x90000000);
        g.fill(x - 5, top - 5, x + mw + 5, top + mh + 5, 0xF0100010);
        g.renderOutline(x - 5, top - 5, mw + 10, mh + 10, 0xFF8A7A60);

        var lines = historyLines(mw - 8);
        int lineH = font.lineHeight + 1;
        int visible = (mh - 8) / lineH;
        int maxScroll = Math.max(0, lines.size() - visible);
        historyScroll = net.minecraft.util.Mth.clamp(historyScroll, 0, maxScroll);
        // Scroll 0 pins the view to the newest lines at the bottom; scrolling walks back in time.
        int first = Math.max(0, lines.size() - visible - historyScroll);
        g.enableScissor(x, top, x + mw, top + mh);
        int y = top + 4;
        for (int i = first; i < Math.min(lines.size(), first + visible); i++) {
            g.drawString(font, lines.get(i), x + 4, y, 0xFFFFFF);
            y += lineH;
        }
        g.disableScissor();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        if (historyOpen) {
            historyScroll += (int) Math.signum(dy) * 3;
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
