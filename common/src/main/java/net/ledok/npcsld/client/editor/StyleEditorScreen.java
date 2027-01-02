package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.util.Codecs;
import net.ledok.npcsld.util.LocalFiles;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.client.dialog.DialogPresentation;
import net.ledok.npcsld.client.dialog.DialogStyle;
import net.ledok.npcsld.client.dialog.DialogStyles;
import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.vectorlib.client.canvas.Anchor;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.Dropdown;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;
import net.ledok.vectorlib.client.canvas.widget.Slider;
import net.ledok.vectorlib.client.canvas.widget.Stack;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.ledok.vectorlib.client.canvas.widget.Toggle;
import net.ledok.vectorlib.client.presentation.CanvasOverlay;
import net.ledok.vectorlib.client.presentation.CanvasScreen;
import net.ledok.vectorlib.client.presentation.Placement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Makes a new dialog style out of an existing one: pick a base, then place and size a live test dialog —
 * drag it, scroll to scale it — and save the result as {@code config:<name>} in
 * {@code config/npcs_ld/styles/}. Colors and textures come from the base; this edits where and how big.
 * <p>
 * A separate screen rather than a panel inside the editor, because the preview has to be draggable to any
 * edge of the real screen: that is the whole point of it.
 */
public final class StyleEditorScreen extends CanvasScreen {
    private static final float COL = 210;
    private static final float MIN_SCALE = 0.25f, MAX_SCALE = 3f;

    /** What the test dialog says. Two options — one of them locked — so option rows are visible too. */
    private static final DialogPayloads.DialogView VIEW = new DialogPayloads.DialogView(
            Component.literal("Preview"),
            Component.literal("Drag me around and scroll to change my size. This is how a line will look."),
            List.of(new DialogPayloads.OptionView(0, Component.literal("Looks good."), true),
                    new DialogPayloads.OptionView(1, Component.literal("A locked option."), false)),
            false, Optional.empty(), Optional.empty(), 0);

    private final @Nullable Screen parent;
    private final @Nullable Runnable onReturn;
    private final Stack stack = Stack.vertical().spacing(4).padding(8);
    private final ScrollPanel scroll = new ScrollPanel(COL, 100, stack);
    private final TextNode status = TextNode.of("").color(0xFF80E080).scale(0.75f).maxWidth((int) inner());

    // ---- the working style: a base plus the placement/size fields this editor owns
    private ResourceLocation baseId;
    private DialogStyle base;
    private DialogStyle.Placement placement;
    private float panelWidth, panelMinHeight;
    private boolean dim;
    /** Keep min height = width × ratio while either slider moves. */
    private boolean lockRatio;
    private double ratio = 0.5; // height / width
    private String saveName = "";
    /** The style without changes: as it was begun from, or saved last. */
    private DialogStyle unchanged;
    /** The name the author may write over: saved here already, or asked about. */
    private String ownName = "";

    private DialogPresentation preview;
    private boolean dragging;
    private @Nullable TextField offsetXField, offsetYField;
    private @Nullable Slider scaleSlider, widthSlider, heightSlider;
    private @Nullable Dropdown<Anchor> anchorDropdown;

    public StyleEditorScreen(@Nullable Screen parent, @Nullable ResourceLocation startFrom, @Nullable Runnable onReturn) {
        super(Component.literal("Style editor"), VectorCanvas.create(COL, 400), Placement.Screen.at(0, 0));
        this.parent = parent;
        this.onReturn = onReturn;
        dimBackground(true);
        ResourceLocation id = startFrom != null && DialogStyles.get().all().containsKey(startFrom)
                ? startFrom : DialogStyle.DEFAULT_ID;
        setBase(id);
        canvas.add(Shapes.rect(0, 0, COL, 4000).fill(0xEE1E1E22));
        canvas.add(scroll);
        rebuildPanel();
    }

    @Override
    protected void init() {
        super.init();
        canvas.size(COL, height);
        scroll.size(COL, height);
    }

    // ---------------------------------------------------------------- model

    private void setBase(ResourceLocation id) {
        baseId = id;
        base = DialogStyles.get().resolve(id);
        placement = base.placement();
        panelWidth = base.width();
        panelMinHeight = base.minHeight();
        ratio = panelMinHeight / panelWidth;
        dim = base.dimBackground();
        unchanged = working();
        refreshPreview();
    }

    /** The style as it would be saved: the base with this editor's fields written over it. */
    private DialogStyle working() {
        return base.withPlacement(placement).withWidth(panelWidth).withMinHeight(panelMinHeight).withDimBackground(dim);
    }

    private void refreshPreview() {
        preview = new DialogPresentation(working(), VIEW);
        preview.revealAll(); // the typewriter is the base's business; the preview should be readable at once
        // The wait_for progress row, so the style's `progress` section (or its inherited option-row look)
        // is visible while styling — in play it only shows on waits that ask for it.
        preview.progress(Component.literal("Zombies slain"), 3, 5);
    }

    private void setPlacement(DialogStyle.Placement p) {
        placement = p;
        // Only the panel's size depends on the style; a moved placement just draws somewhere else.
    }

    private static float inner() { return COL - 16 - 8; }

    // ---------------------------------------------------------------- the settings panel

    private void rebuildPanel() {
        stack.clear();
        offsetXField = offsetYField = null;
        scaleSlider = widthSlider = heightSlider = null;
        anchorDropdown = null;

        stack.item(TextNode.of("Style editor").color(0xFF7DF9FF).shadow(true));
        note("Pick a base, then drag the test dialog where you want it and scroll to size it. "
                + "Colors and textures stay the base's.");
        stack.gap(2);

        List<ResourceLocation> ids = new ArrayList<>(DialogStyles.get().all().keySet());
        ids.sort(java.util.Comparator.comparing(ResourceLocation::toString));
        dropdown("base style", ids, baseId, ResourceLocation::toString, id -> { setBase(id); rebuildPanel(); })
                .searchable(true);

        dropdown("presentation", List.of(DialogStyle.PlacementMode.values()), placement.mode(),
                m -> Codecs.key(m), m -> { setPlacement(placement.withMode(m)); rebuildPanel(); });

        switch (placement.mode()) {
            case SCREEN -> {
                anchorDropdown = dropdown("screen anchor", List.of(Anchor.values()), placement.screenAnchor(),
                        a -> a.name().toLowerCase(Locale.ROOT),
                        a -> { setPlacement(placement.withScreenAnchor(a).withOffset(0, 0)); thenRefreshOffsets(); });
                label("offset from the anchor (GUI px) — or drag the preview");
                Stack row = Stack.horizontal().spacing(4);
                offsetXField = numberField(inner() / 2 - 2, placement.offsetX(),
                        v -> setPlacement(placement.withOffset(v, placement.offsetY())));
                offsetYField = numberField(inner() / 2 - 2, placement.offsetY(),
                        v -> setPlacement(placement.withOffset(placement.offsetX(), v)));
                row.item(offsetXField);
                row.item(offsetYField);
                stack.item(row);
                scaleSlider = slider("scale (text too) — or scroll over the preview", MIN_SCALE, MAX_SCALE, 0.05, placement.scale(),
                        v -> setPlacement(placement.withScale(v.floatValue())), v -> String.format(Locale.ROOT, "%.2f×", v));
            }
            case WORLD_ANCHORED -> {
                note("Follows the NPC on screen. Previewed at the screen centre; in the world it sits above the NPC.");
                scaleSlider = slider("scale", MIN_SCALE, MAX_SCALE, 0.05, placement.scale(),
                        v -> setPlacement(placement.withScale(v.floatValue())), v -> String.format(Locale.ROOT, "%.2f×", v));
                heightAboveNpc();
            }
            case IN_WORLD -> {
                note("A billboard in the world; the player keeps walking and clicks it. Previewed at the screen centre.");
                slider("world scale (blocks per unit)", 0.005, 0.05, 0.001, placement.worldScale(),
                        v -> setPlacement(placement.withWorldScale(v.floatValue())), v -> String.format(Locale.ROOT, "%.3f", v));
                slider("item light (0–15; 15 = as bright as on screen)", 0, 15, 1, placement.itemLight(),
                        v -> setPlacement(placement.withItemLight((int) Math.round(v))), v -> Integer.toString((int) Math.round(v)));
                heightAboveNpc();
            }
        }

        widthSlider = slider("panel width", 120, 600, 10, panelWidth, v -> {
            panelWidth = v.floatValue();
            if (lockRatio) { panelMinHeight = clampHeight(panelWidth * ratio); if (heightSlider != null) heightSlider.value(panelMinHeight); }
            refreshPreview();
        }, v -> String.format(Locale.ROOT, "%d", (int) v));
        heightSlider = slider("panel min height (it still grows for long text)", 20, 400, 5, panelMinHeight, v -> {
            panelMinHeight = v.floatValue();
            if (lockRatio && ratio > 0) { panelWidth = clampWidth(panelMinHeight / ratio); if (widthSlider != null) widthSlider.value(panelWidth); }
            refreshPreview();
        }, v -> String.format(Locale.ROOT, "%d", (int) v));
        Stack ratioRow = Stack.horizontal().spacing(4);
        ratioRow.item(Toggle.of(inner() * 0.55f, "keep proportion", lockRatio, v -> lockRatio = v));
        TextField ratioField = new TextField(inner() * 0.45f - 4, ratioText(), s -> parseRatio(s).ifPresent(r -> ratio = r));
        ratioField.hint("4:3  16:9  0.5").size(inner() * 0.45f - 4, 16);
        ratioRow.item(ratioField);
        stack.item(ratioRow);
        note("width : height — e.g. 4:3, 16:9, or a plain number for height ÷ width.");
        stack.item(Toggle.of(inner(), "dim the background", dim, v -> dim = v));
        stack.gap(6);

        label("save as (letters, digits, _ . / -)");
        TextField name = new TextField(inner(), saveName, s -> saveName = s);
        name.hint("holo_right_middle_screen").size(inner(), 16);
        name.onSubmit(this::save);
        stack.item(name);
        stack.item(Button.of(inner(), "Save style", this::save).size(inner(), 16));
        stack.item(status);
        note("Saved to config/npcs_ld/styles/ on this computer only. Other players on a server see the "
                + "default unless they have the file too — ship it in a resource pack for them.");
        stack.gap(6);
        stack.item(Button.of(inner(), "← Back to the NPC editor", this::onClose).size(inner(), 16));
        stack.layout();
    }

    private static float clampWidth(double w) { return (float) Mth.clamp(w, 120, 600); }
    private static float clampHeight(double h) { return (float) Mth.clamp(h, 20, 400); }

    private String ratioText() {
        // Show a familiar form when the ratio is one: 4:3 → "4:3"; otherwise the raw height/width.
        for (int[] c : new int[][] { {4, 3}, {16, 9}, {3, 2}, {1, 1}, {2, 1}, {3, 1}, {21, 9} }) {
            if (Math.abs(ratio - (double) c[1] / c[0]) < 1e-3) return c[0] + ":" + c[1];
        }
        return String.format(Locale.ROOT, "%.3f", ratio);
    }

    /** "16:9", "16/9", "16 9" mean width:height; a bare number is height ÷ width. */
    private static Optional<Double> parseRatio(String s) {
        String t = s.trim();
        if (t.isEmpty()) return Optional.empty();
        try {
            String[] parts = t.split("[:/ ]+");
            if (parts.length == 2) {
                double w = Double.parseDouble(parts[0]), h = Double.parseDouble(parts[1]);
                return w > 0 && h > 0 ? Optional.of(h / w) : Optional.empty();
            }
            double r = Double.parseDouble(t);
            return r > 0 ? Optional.of(r) : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * Re-express the dragged position as the nearest of the nine anchors plus a small offset. Offsets are
     * GUI pixels and do not scale with the screen — only the anchor does — so a panel dragged to the far
     * corner from {@code bottom_center} would fall off a smaller screen. Anchored to that corner, it stays
     * put on every screen.
     */
    private void snapToNearestAnchor() {
        VectorCanvas c = preview.canvas();
        Placement.Screen p = previewPlacement();
        float[] tl = p.resolve(width, height, c.width(), c.height());
        float w = c.width() * p.scale(), h = c.height() * p.scale();
        Anchor best = placement.screenAnchor();
        float bx = placement.offsetX(), by = placement.offsetY(), bestD = Float.MAX_VALUE;
        for (Anchor a : Anchor.values()) {
            float ox = (tl[0] + a.fx * w) - a.fx * width;
            float oy = (tl[1] + a.fy * h) - a.fy * height;
            float d = ox * ox + oy * oy;
            if (d < bestD) { bestD = d; best = a; bx = ox; by = oy; }
        }
        setPlacement(placement.withScreenAnchor(best).withOffset(Math.round(bx), Math.round(by)));
        if (anchorDropdown != null) anchorDropdown.select(best);
        thenRefreshOffsets();
    }

    private void heightAboveNpc() {
        slider("height above the NPC (blocks)", 0, 4, 0.05, placement.npcOffset().y,
                v -> setPlacement(placement.withNpcOffset(new Vec3(placement.npcOffset().x, v, placement.npcOffset().z))),
                v -> String.format(Locale.ROOT, "%.2f", v));
    }

    private void label(String text) { stack.item(TextNode.of(text).color(0xFFB0B0B0).scale(0.8f).maxWidth((int) inner())); }
    private void note(String text) { stack.item(TextNode.of(text).color(0xFF808080).scale(0.75f).maxWidth((int) inner())); }

    private <T> Dropdown<T> dropdown(String label, List<T> options, T selected,
                                     java.util.function.Function<T, String> labeler, java.util.function.Consumer<T> onSelect) {
        label(label);
        Dropdown<T> d = new Dropdown<>(inner(), options, selected, t -> Component.literal(labeler.apply(t)), onSelect);
        d.size(inner(), 16);
        stack.item(d);
        return d;
    }

    private Slider slider(String label, double min, double max, double step, double value,
                          java.util.function.Consumer<Double> onChange, java.util.function.DoubleFunction<String> fmt) {
        label(label);
        Slider s = new Slider(inner(), min, max, step, value, onChange);
        s.formatter(v -> Component.literal(fmt.apply(v))).size(inner(), 14);
        stack.item(s);
        return s;
    }

    private TextField numberField(float width, float value, java.util.function.Consumer<Float> onChange) {
        TextField f = new TextField(width, fmt(value), s -> {
            try { onChange.accept(Float.parseFloat(s)); } catch (NumberFormatException ignored) { /* mid-edit */ }
        });
        f.filter(s -> s.isEmpty() || s.matches("-?\\d*\\.?\\d*")).size(width, 16);
        return f;
    }

    private static String fmt(float v) {
        return v == Math.rint(v) ? String.valueOf((int) v) : String.format(Locale.ROOT, "%.1f", v);
    }

    /** After an anchor change the offsets were reset; show that. */
    private void thenRefreshOffsets() {
        if (offsetXField != null) offsetXField.text(fmt(placement.offsetX()));
        if (offsetYField != null) offsetYField.text(fmt(placement.offsetY()));
    }

    private void save() {
        String name = saveName.trim();
        if (name.isEmpty()) { status.color(0xFFFF8080).text("give it a name first"); return; }
        String file = DialogStyles.localName(name);
        try {
            if (!file.equals(ownName) && Files.exists(LocalFiles.file(DialogStyles.localDir(), file))) {
                ownName = file;
                status.color(0xFFFF8080).text("There is one called " + file + ". Save once more to replace it.");
                return;
            }
            DialogStyle style = working();
            ResourceLocation id = DialogStyles.get().saveLocal(name, style);
            ownName = file;
            unchanged = style;
            status.color(0xFF80E080).text("saved as " + id + " — pick it in the NPC's style dropdown");
            NpcsLd.LOGGER.info("Saved dialog style {} to {}", id, DialogStyles.localDir());
        } catch (IOException | RuntimeException e) {
            status.color(0xFFFF8080).text("could not save: " + e.getMessage());
            NpcsLd.LOGGER.error("Failed to save dialog style {}", name, e);
        }
    }

    // ---------------------------------------------------------------- preview

    /** Where the test dialog is drawn. World modes have no screen position of their own, so: the centre. */
    private Placement.Screen previewPlacement() {
        return switch (placement.mode()) {
            case SCREEN, PINNED -> new Placement.Screen(placement.screenAnchor(), placement.offsetX(), placement.offsetY(),
                    placement.screenAnchor(), placement.scale());
            case WORLD_ANCHORED -> Placement.Screen.center().scale(placement.scale());
            case IN_WORLD -> Placement.Screen.center();
        };
    }

    private boolean overPreview(double mouseX, double mouseY) {
        if (mouseX < COL) return false; // the settings panel wins there
        VectorCanvas c = preview.canvas();
        Placement.Screen p = previewPlacement();
        float[] tl = p.resolve(width, height, c.width(), c.height());
        double lx = (mouseX - tl[0]) / p.scale(), ly = (mouseY - tl[1]) / p.scale();
        return lx >= 0 && ly >= 0 && lx <= c.width() && ly <= c.height();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        preview.tick(partialTick);
        Placement.Screen p = previewPlacement();
        VectorCanvas c = preview.canvas();
        float[] tl = p.resolve(width, height, c.width(), c.height());
        float[] local = c.transform.toLocal((float) ((mouseX - tl[0]) / p.scale()), (float) ((mouseY - tl[1]) / p.scale()));
        preview.hover(overPreview(mouseX, mouseY) ? preview.rowAt(local[0], local[1]) : -1);
        CanvasOverlay.renderScreen(c, p, graphics, width, height);
        if (placement.mode() == DialogStyle.PlacementMode.SCREEN) {
            // A faint frame so the drop position reads even on a busy world behind it.
            float w = c.width() * p.scale(), h = c.height() * p.scale();
            graphics.renderOutline((int) tl[0] - 2, (int) tl[1] - 2, (int) w + 4, (int) h + 4, dragging ? 0x80FFFFFF : 0x3FFFFFFF);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && placement.mode() == DialogStyle.PlacementMode.SCREEN && overPreview(mouseX, mouseY)) {
            input.setFocus(null);
            dragging = true;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging) {
            setPlacement(placement.withOffset(placement.offsetX() + (float) dragX, placement.offsetY() + (float) dragY));
            thenRefreshOffsets();
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (dragging) {
            dragging = false;
            snapToNearestAnchor(); // also rounds to whole pixels: the file should not carry 37.499998
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (placement.mode() != DialogStyle.PlacementMode.IN_WORLD && overPreview(mouseX, mouseY)) {
            float s = Mth.clamp(placement.scale() * (float) Math.pow(1.05, scrollY), MIN_SCALE, MAX_SCALE);
            s = Math.round(s * 100) / 100f;
            setPlacement(placement.withScale(s));
            if (scaleSlider != null) scaleSlider.value(s);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        if (working().equals(unchanged)) { back(); return; }
        float w = COL - 12, h = 62; // the canvas is no wider than the column
        CanvasGroup popup = new CanvasGroup();
        popup.at(6, (height - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of("This style is not saved.").at(8, 10).maxWidth((int) (w - 16)));
        popup.add(Button.of(100, "Close anyway", this::back).size(100, 16)).at(8, h - 24);
        popup.add(Button.of(70, "Cancel", canvas::closePopups).size(70, 16)).at(w - 78, h - 24);
        canvas.showPopup(null, popup);
    }

    private void back() {
        Minecraft.getInstance().setScreen(parent);
        if (onReturn != null) onReturn.run();
    }
}
