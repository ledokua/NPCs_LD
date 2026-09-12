package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.menu.ItemPickMenu;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.CanvasInput;
import net.ledok.vectorlib.client.canvas.Cursors;
import net.ledok.vectorlib.client.canvas.Interactive;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;
import net.ledok.vectorlib.client.canvas.widget.Stack;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * Item chooser: your inventory as a clickable grid (picks carry the stack's data components), a search over
 * every registered item, and — when EMI is installed — EMI's panels beside it (drag any EMI stack onto the
 * window to pick it). A slot-less container screen because recipe viewers only attach to those; the canvas
 * plumbing mirrors {@code CanvasScreen}. Returns to the previous screen (its state intact) after picking.
 */
public final class ItemPickScreen extends AbstractContainerScreen<ItemPickMenu> {
    private static final float W = 260;
    private static final float CELL = 20;
    private static final int MAX_RESULTS = 40;

    private final @Nullable Screen parent;
    private final Consumer<ResourceLocation> onId;
    private final @Nullable Consumer<ItemStack> onStack;
    private final @Nullable Consumer<net.minecraft.tags.TagKey<Item>> onTag;

    private final VectorCanvas canvas = VectorCanvas.create(400, 240);
    private final CanvasInput input = new CanvasInput(canvas);
    private final CanvasGroup panel = new CanvasGroup();
    private final Stack results = Stack.vertical().spacing(2).padding(2);
    private ScrollPanel scroll;
    private TextField search;
    private float panelH = 240;

    public ItemPickScreen(@Nullable Screen parent, Consumer<ResourceLocation> onId, @Nullable Consumer<ItemStack> onStack) {
        this(parent, onId, onStack, null);
    }

    public ItemPickScreen(@Nullable Screen parent, Consumer<ResourceLocation> onId, @Nullable Consumer<ItemStack> onStack,
                          @Nullable Consumer<net.minecraft.tags.TagKey<Item>> onTag) {
        super(new ItemPickMenu(0, Minecraft.getInstance().player.getInventory()),
                Minecraft.getInstance().player.getInventory(), Component.literal("Pick an item"));
        this.parent = parent;
        this.onId = onId;
        this.onStack = onStack;
        this.onTag = onTag;
        canvas.add(panel);
    }

    @Override
    protected void init() {
        panelH = Math.min(276, height - 20);
        imageWidth = (int) W;
        imageHeight = (int) panelH;
        super.init(); // computes leftPos / topPos from the image size
        canvas.size(width, height);
        panel.at(leftPos, topPos);
        buildPanel();
    }

    private float gridTop() { return panelH - 4 * CELL - 26; }

    private void buildPanel() {
        panel.clear();
        panel.add(Shapes.roundRect(0, 0, W, panelH, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        panel.add(TextNode.of("Pick an item").at(8, 8).color(0xFF7DF9FF).shadow(true));
        panel.add(TextNode.of("§8drag from EMI · click below · or search").at(W - 24, 9).align(TextNode.Align.RIGHT).scale(0.7f));
        panel.add(Button.of(16, "✕", this::onClose).size(16, 16)).at(W - 22, 6);

        search = new TextField(W - 16, "", s -> rebuildResults());
        search.hint("search all items…");
        search.size(W - 16, 16);
        panel.add(search).at(8, 22);
        scroll = new ScrollPanel(W - 16, gridTop() - 56, results);
        panel.add(scroll).at(8, 42);
        rebuildResults();

        panel.add(TextNode.of("your inventory §8(picks carry the item's data · ✱ = has data)").at(8, gridTop() - 10)
                .color(0xFFB0B0B0).scale(0.75f).pickable(false));
        var player = Minecraft.getInstance().player;
        for (int i = 0; i < 36; i++) {
            int idx = i;
            float[] cell = invCell(i);
            Button b = Button.of(CELL, "", () -> {
                if (player == null) return;
                ItemStack s = player.getInventory().getItem(idx);
                if (s.isEmpty()) return;
                pickStack(s.copy());
            });
            b.size(CELL, CELL);
            panel.add(b).at(cell[0], cell[1]);
        }
        input.focus(search);
    }

    /** Local top-left of an inventory index's cell: three main rows, then the hotbar row. */
    private float[] invCell(int index) {
        int row = index < 9 ? 3 : (index - 9) / 9;
        int col = index < 9 ? index : (index - 9) % 9;
        return new float[] { 8 + col * CELL + (W - 16 - 9 * CELL) / 2, gridTop() + row * CELL };
    }

    private void rebuildResults() {
        results.clear();
        String q = search.text().trim().toLowerCase(Locale.ROOT);
        float inner = W - 16 - 10;
        int shown = 0, total = 0;
        if (onTag != null && q.startsWith("#")) { // item tags: type # to browse them
            String tq = q.substring(1);
            var tags = BuiltInRegistries.ITEM.getTagNames()
                    .filter(t -> tq.isEmpty() || t.location().toString().contains(tq))
                    .sorted(java.util.Comparator.comparing(t -> t.location().toString()))
                    .limit(MAX_RESULTS).toList();
            for (var tag : tags) {
                Button b = Button.of(inner, "§6#" + tag.location(), () -> { onTag.accept(tag); onClose(); })
                        .align(TextNode.Align.LEFT);
                b.size(inner, 14);
                results.item(b);
            }
            if (tags.isEmpty()) results.item(TextNode.of("§8(no matching item tags)").scale(0.75f));
            results.layout();
            if (scroll != null) scroll.scrollTo(0);
            return;
        }
        if (onTag != null && q.isEmpty()) results.item(TextNode.of("§8type # to browse item tags").scale(0.75f));
        for (Item item : BuiltInRegistries.ITEM) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            String name = item.getDescription().getString();
            if (!q.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(q) && !id.toString().contains(q)) continue;
            total++;
            if (shown >= MAX_RESULTS) continue;
            shown++;
            Button b = Button.of(inner, name + " §8" + id.getPath(), () -> pickId(id)).align(TextNode.Align.LEFT);
            b.size(inner, 14);
            results.item(b);
        }
        if (total > shown) results.item(TextNode.of("§8…" + (total - shown) + " more — keep typing").scale(0.75f));
        results.layout();
        if (scroll != null) scroll.scrollTo(0);
    }

    private void pickId(ResourceLocation id) {
        onId.accept(id);
        onClose();
    }

    private void pickStack(ItemStack stack) {
        if (onStack != null) onStack.accept(stack);
        else onId.accept(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        onClose();
    }

    /** Back to the opener; its canvas (open popups included) is untouched. No container-close packet. */
    @Override
    public void onClose() {
        if (parent != null) Minecraft.getInstance().setScreen(parent);
        else super.onClose();
    }

    // ---------------------------------------------------------------- rendering

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick); // background; EMI draws its panels around this
        input.tick(partialTick);
        Cursors.set(input.hoveredInteractive() != null ? input.hoveredInteractive().cursor() : Interactive.Cursor.DEFAULT);
        canvas.renderHud(graphics, 0, 0, 1);
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        for (int i = 0; i < 36; i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.isEmpty()) continue;
            float[] cell = invCell(i);
            int x = (int) (panel.transform.x + cell[0]) + 2, y = (int) (panel.transform.y + cell[1]) + 2;
            graphics.renderItem(s, x, y);
            graphics.renderItemDecorations(font, s, x, y);
            if (!s.getComponentsPatch().isEmpty()) {
                graphics.drawString(font, "§6✱", x + 11, y - 2, 0xFFFFAA00, true);
            }
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        // The canvas draws the whole panel; nothing container-shaped to draw.
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        // No slot labels either.
    }

    @Override
    public void removed() {
        Cursors.reset();
        super.removed();
    }

    // ---------------------------------------------------------------- input → canvas (mirrors CanvasScreen)

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        input.mouseMoved((float) mouseX, (float) mouseY);
        super.mouseMoved(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (input.mouseDown((float) mouseX, (float) mouseY, button)) return true;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (input.mouseUp((float) mouseX, (float) mouseY, button)) return true;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (input.mouseMoved((float) mouseX, (float) mouseY)) return true;
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (input.scroll((float) mouseX, (float) mouseY, scrollY)) return true;
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (input.keyPressed(keyCode, scanCode, modifiers)) return true;
        // While typing in the search, letters must not trigger the container's inventory-key close.
        if (input.focusedNode() != null && keyCode != 256) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (input.charTyped(c, modifiers)) return true;
        return super.charTyped(c, modifiers);
    }

    /** Escape drops search focus first, then closes back to the opener. */
    @Override
    public boolean shouldCloseOnEsc() {
        if (input.focusedNode() != null) {
            input.setFocus(null);
            return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- EMI hooks (called by the optional plugin)

    /** An EMI stack was dropped on the window: pick it, data components included. */
    public boolean emiPick(ItemStack stack) {
        if (stack.isEmpty()) return false;
        pickStack(stack);
        return true;
    }

    /** The UI as {x, y, width, height}; EMI keeps its panels outside this. */
    public int[] emiScreenBounds() {
        return new int[] { leftPos, topPos, (int) W, (int) panelH };
    }

    /** Highlight the whole window while an EMI stack is being dragged. */
    public void renderEmiDropTarget(GuiGraphics graphics) {
        graphics.fill(leftPos, topPos, leftPos + (int) W, topPos + (int) panelH, 0x4433BB33);
    }
}
