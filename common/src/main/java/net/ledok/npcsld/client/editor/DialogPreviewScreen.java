package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.client.dialog.DialogPlacements;
import net.ledok.npcsld.client.dialog.DialogPresentation;
import net.ledok.npcsld.client.dialog.DialogStyle;
import net.ledok.npcsld.client.dialog.InlineIcons;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.CanvasNode;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.Dropdown;
import net.ledok.vectorlib.client.canvas.widget.Stack;
import net.ledok.vectorlib.client.presentation.CanvasOverlay;
import net.ledok.vectorlib.client.presentation.CanvasScreen;
import net.ledok.vectorlib.client.presentation.Placement;
import net.ledok.vectorlib.client.presentation.ScreenProjection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * The text editor's ▶ preview: the edited text shown as the real thing over the world — a line at its style's true
 * size and place, typing with its sounds, rows lighting up under the mouse; a bubble above the NPC's head — with a
 * small bar to try another style, replay the typewriter and go back. Back or Esc returns to the dialog editor with
 * the text editor still open (the popup lives on the editor's canvas, as it does across the item picker).
 * <p>
 * Shows the text as it was when the preview opened: the text editor cannot be reached while this is up.
 */
public final class DialogPreviewScreen extends CanvasScreen {
    private static final float BAR_W = 160;
    private static final int KEY_ENTER = 257, KEY_NUMPAD_ENTER = 335, KEY_SPACE = 32;

    private final @Nullable Screen parent;
    private final StyledPreview.Home home;
    private final Component text;
    private final @Nullable NpcEntity npc;
    private final Consumer<ResourceLocation> onBack;
    private final CanvasGroup barBackground = new CanvasGroup();
    private final Stack stack = Stack.vertical().spacing(4).padding(6);

    private ResourceLocation styleId;
    private StyledPreview.Built built;
    /** The line's placement over the NPC, for world-anchored styles with an NPC; else null. */
    private @Nullable Placement.WorldAnchored anchored;
    /** The bubble shown above the NPC, while one is. */
    private @Nullable CanvasOverlay.Handle bubble;
    /** Server translations the preview was built with; {@code {t:}} keys re-render when newer ones arrive. */
    private int langVersion;
    private float[] drawnAt = { 0, 0 };
    private float drawnScale = 1;
    private int mouseX, mouseY;
    private float partialTick;

    /** @param onBack gets the style picked last, for the text editor's dropdown. */
    DialogPreviewScreen(@Nullable Screen parent, StyledPreview.Home home, Component text, ResourceLocation styleId,
                        @Nullable NpcEntity npc, Consumer<ResourceLocation> onBack) {
        super(Component.literal("Dialog preview"), VectorCanvas.create(BAR_W, 100), Placement.Screen.at(6, 6));
        this.parent = parent;
        this.home = home;
        this.text = text;
        this.npc = npc;
        this.onBack = onBack;
        this.styleId = styleId;
        dimBackground(false); // the line's own style decides, as in play
        canvas.add(barBackground);
        canvas.add(stack);
        rebuildPreview();
        rebuildBar();
    }

    private boolean npcPresent() {
        var level = Minecraft.getInstance().level;
        return npc != null && !npc.isRemoved() && npc.level() == level;
    }

    /** A fresh presentation: the typewriter starts over. */
    private void rebuildPreview() {
        hideBubble();
        langVersion = LangKeys.serverVersion();
        built = StyledPreview.build(home, text, styleId, npc);
        anchored = null;
        if (built.dialog() != null) {
            DialogStyle.Placement sp = built.style().placement();
            if (sp.mode() == DialogStyle.PlacementMode.WORLD_ANCHORED && npcPresent()
                    && DialogPlacements.of(sp, npc.getId()) instanceof Placement.WorldAnchored wa) {
                anchored = wa;
            }
        } else if (npcPresent()) {
            // Above the head as NpcBubbles shows it; the world keeps rendering under a screen.
            DialogStyle.Bubble b = built.style().bubble();
            NpcEntity n = npc;
            bubble = CanvasOverlay.show(built.canvas(), Placement.InWorld.billboard(
                    () -> n.isRemoved() ? null : n.position().add(0, n.getBbHeight() + b.yOffset(), 0),
                    b.worldScale()).depthTest(!built.seeThrough()));
        }
    }

    private void rebuildBar() {
        float inner = BAR_W - 12;
        stack.clear();
        stack.item(TextNode.of(built.dialog() != null ? "Dialog preview" : "Bubble preview").color(0xFF7DF9FF).shadow(true));
        Dropdown<ResourceLocation> styles = new Dropdown<>(inner, StyledPreview.styleIds(), styleId,
                id -> Component.literal(id.toString()), id -> { styleId = id; rebuildPreview(); rebuildBar(); });
        styles.searchable(true);
        styles.size(inner, 16);
        styles.tooltip(Component.literal("Preview another style — the node keeps its own"));
        stack.item(styles);
        stack.item(Button.of(inner, built.dialog() != null ? "↻ replay the typewriter" : "↻ show again", this::rebuildPreview)
                .size(inner, 16));
        stack.item(Button.of(inner, "← back to the text", this::onClose).size(inner, 16));
        stack.item(TextNode.of(note()).color(0xFF909090).scale(0.75f).maxWidth((int) inner));
        stack.layout();
        barHeight = stack.height();
        barBackground.clear();
        barBackground.add(Shapes.roundRect(0, 0, BAR_W, barHeight, 3).fill(0xE01E1E22));
    }

    /** Height of the bar's panel; the canvas itself spans the window, so the style list can open at full length. */
    private float barHeight;

    @Override
    protected void init() {
        super.init();
        canvas.size(Math.max(BAR_W, width - 6), Math.max(0, height - 6));
    }

    /** Whether the pointer is over the bar (not merely over its window-sized canvas). */
    private boolean overBar(double mouseX, double mouseY) {
        return mouseX >= 6 && mouseX < 6 + BAR_W && mouseY >= 6 && mouseY < 6 + barHeight;
    }

    private String note() {
        if (built.dialog() == null) {
            return npcPresent() ? "Above the NPC's head in the world, as in play; at the screen centre while the NPC is out of view."
                    : "At the screen centre: the editor has no NPC to float it over.";
        }
        String where = switch (built.style().placement().mode()) {
            case SCREEN -> "At the style's place and size on screen, as in play.";
            case PINNED -> "Pinned: at its place on the HUD, as in play. It takes no clicks there, so it has no continue row.";
            case WORLD_ANCHORED -> anchored != null ? "Follows the NPC on screen, as in play."
                    : "At the style's screen place: the editor has no NPC to anchor it to.";
            case IN_WORLD -> npcPresent() ? "A billboard in the world in play; previewed at the screen centre."
                    : "At the style's screen place: the editor has no NPC to anchor it to.";
        };
        return where + " A click, Enter or Space shows the whole text at once.";
    }

    /** Whether the bubble's spot above the NPC's head is on screen this frame. */
    private boolean headInView() {
        if (!npcPresent()) return false;
        DialogStyle.Bubble b = built.style().bubble();
        ScreenProjection.Result r = ScreenProjection.project(npc.position().add(0, npc.getBbHeight() + b.yOffset(), 0));
        return !r.behind() && r.onScreen();
    }

    private void hideBubble() {
        if (bubble != null) { bubble.hide(); bubble = null; }
    }

    // ---------------------------------------------------------------- drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        this.partialTick = partialTick;
        InlineIcons.beginFrame();
        super.render(g, mouseX, mouseY, partialTick); // the line is drawn as the backdrop, under the bar
        InlineIcons.renderTooltip(g, font, mouseX, mouseY, this::underPointer);
    }

    @Override
    protected void drawBackground(GuiGraphics g) {
        if (langVersion != LangKeys.serverVersion()) rebuildPreview();
        DialogPresentation p = built.dialog();
        if (p == null) {
            if (bubble == null || !headInView()) {
                // No NPC, or it is out of view and a screen keeps the player from turning to it.
                VectorCanvas c = built.canvas();
                c.renderHud(g, (width - c.width()) / 2f, (height - c.height()) / 2f, 1);
            }
            return;
        }
        DialogStyle.Placement sp = p.style().placement();
        // Only the blocking DialogScreen dims in play; pinned lines and in_world billboards are overlays.
        boolean blocking = sp.mode() == DialogStyle.PlacementMode.SCREEN || sp.mode() == DialogStyle.PlacementMode.WORLD_ANCHORED
                || (sp.mode() == DialogStyle.PlacementMode.IN_WORLD && !npcPresent());
        if (blocking && p.style().dimBackground()) g.fill(0, 0, width, height, 0x60000000);
        p.tick(partialTick);
        VectorCanvas c = p.canvas();
        Placement.Screen fallback = DialogPlacements.screen(sp); // where play puts a world mode with no NPC
        float s = switch (sp.mode()) {
            case SCREEN, PINNED -> fallback.scale();
            case WORLD_ANCHORED -> anchored != null ? sp.scale() * DialogPlacements.uiFactor() : fallback.scale();
            case IN_WORLD -> npcPresent() ? DialogPlacements.uiFactor() : fallback.scale();
        };
        float[] at = switch (sp.mode()) {
            case SCREEN, PINNED -> fallback.resolve(width, height, c.width(), c.height());
            // Scaled live: the window or GUI scale may have changed since the placement was built.
            case WORLD_ANCHORED -> anchored != null
                    ? CanvasOverlay.resolveWorldAnchored(c, anchored.scale(s), width, height) : null;
            case IN_WORLD -> npcPresent() ? Placement.Screen.center().scale(s).resolve(width, height, c.width(), c.height()) : null;
        };
        if (at == null) {
            s = fallback.scale();
            at = fallback.resolve(width, height, c.width(), c.height());
        }
        drawnAt = at;
        drawnScale = s;
        p.hover(overBar(mouseX, mouseY) || canvas.hasPopup() ? -1 : rowAt(mouseX, mouseY));
        c.renderHud(g, at[0], at[1], s);
    }

    private int rowAt(double mouseX, double mouseY) {
        DialogPresentation p = built.dialog();
        if (p == null) return -1;
        // Through the canvas' own transform: the open animation moves it.
        float[] local = p.canvas().transform.toLocal((float) ((mouseX - drawnAt[0]) / drawnScale),
                (float) ((mouseY - drawnAt[1]) / drawnScale));
        return p.rowAt(local[0], local[1]);
    }

    /** Whether {@code node} is what the pointer is over in the line (item tooltips); the bar covers it. */
    private boolean underPointer(CanvasNode node) {
        DialogPresentation p = built.dialog();
        if (p == null || overBar(mouseX, mouseY) || canvas.hasPopup()) return false;
        var hit = p.canvas().pick((mouseX - drawnAt[0]) / drawnScale, (mouseY - drawnAt[1]) / drawnScale);
        return hit != null && hit.path().contains(node);
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        DialogPresentation p = built.dialog();
        if (button == 0 && p != null && !p.fullyRevealed()) { p.revealAll(); return true; }
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        DialogPresentation p = built.dialog();
        // Before the bar's focused button or dropdown gets the key (a clicked bar widget keeps focus); an open style
        // list or its search field takes keys first.
        if (!canvas.hasPopup() && p != null && !p.fullyRevealed()
                && (key == KEY_ENTER || key == KEY_NUMPAD_ENTER || key == KEY_SPACE)) {
            p.revealAll();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        hideBubble();
        Minecraft.getInstance().setScreen(parent);
        onBack.accept(styleId);
    }

    @Override
    public void removed() {
        hideBubble(); // however the screen goes, the bubble must not outlive it
        super.removed();
    }
}
