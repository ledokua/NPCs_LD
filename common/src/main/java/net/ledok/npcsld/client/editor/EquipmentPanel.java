package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.EditorPayloads;
import net.ledok.npcsld.npc.NpcData;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.vectorlib.client.canvas.Rect;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.Toggle;
import net.ledok.vectorlib.client.canvas.widget.Widget;
import net.minecraft.world.entity.EquipmentSlot;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Full-area equipment editor: the NPC's six slots on the left (with per-slot render-hiding), the player's
 * whole inventory as a picker grid below, and the live preview top-right. Pick a stack (or ∅), then click
 * an NPC slot — the stack is copied there, any item into any slot. Item icons are drawn by the screen.
 */
public final class EquipmentPanel extends Widget {
    public static final EquipmentSlot[] SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND };
    private static final float SLOT = 20, CELL = 20;

    private @Nullable NpcEntity npc;
    private NpcData data = NpcData.DEFAULT;
    private @Nullable Runnable onBack;
    /** -2 = nothing picked, -1 = ∅ (clear), 0..35 = player inventory index. */
    private int picked = -2;
    private final float[] previewLocal = new float[4];

    public EquipmentPanel() {
        super(240, 200);
    }

    public void show(NpcEntity npc) {
        this.npc = npc;
        this.data = npc.data();
        this.picked = -2;
        refresh();
    }

    public void onBack(Runnable r) { onBack = r; }

    /** Root-space {x1, y1, x2, y2} of the preview box, or null. */
    public float @Nullable [] previewRect() {
        if (npc == null || previewLocal[2] < 40) return null;
        float[] a = localToRoot(previewLocal[0], previewLocal[1]);
        float[] b = localToRoot(previewLocal[0] + previewLocal[2], previewLocal[1] + previewLocal[3]);
        return new float[] { a[0], a[1], b[0], b[1] };
    }

    /** Root-space top-left corners of the six NPC slot boxes (order of {@link #SLOTS}). */
    public float @Nullable [][] slotCorners() {
        if (npc == null) return null;
        float[][] out = new float[SLOTS.length][];
        for (int i = 0; i < SLOTS.length; i++) out[i] = localToRoot(12, slotY(i));
        return out;
    }

    /** Root-space top-left corners of the 36 inventory cells, indexed by inventory slot. */
    public float @Nullable [][] invCorners() {
        if (npc == null) return null;
        float[][] out = new float[36][];
        for (int i = 0; i < 36; i++) {
            float[] cell = invCell(i);
            out[i] = localToRoot(cell[0], cell[1]);
        }
        return out;
    }

    private float slotY(int index) { return 30 + index * (SLOT + 6); }
    private float invGridY() { return height - 4 * CELL - 16; }

    /** Local top-left of an inventory index's cell: three main rows, then the hotbar row (chest-style). */
    private float[] invCell(int index) {
        int row = index < 9 ? 3 : (index - 9) / 9;
        int col = index < 9 ? index : (index - 9) % 9;
        return new float[] { 12 + col * CELL, invGridY() + row * CELL };
    }

    @Override
    public Rect bounds() { return new Rect(0, 0, width, height); }

    @Override public void onHoverChanged(boolean hovered) { this.hovered = hovered; }
    @Override public void onFocusChanged(boolean focused) { this.focused = focused; }

    @Override
    protected void rebuild() {
        add(Shapes.rect(0, 0, width, height).fill(0xFF232323));
        previewLocal[2] = 0;
        if (npc == null) return;
        Button back = Button.of(16, "◀", () -> { if (onBack != null) onBack.run(); });
        back.size(16, 14);
        add(back).at(8, 5);
        add(TextNode.of("Equipment — " + data.name().getString()).at(28, 8).color(0xFF7DF9FF).shadow(true));

        // NPC slots with per-slot render hiding.
        for (int i = 0; i < SLOTS.length; i++) {
            int idx = i;
            float y = slotY(i);
            Button slot = Button.of(SLOT, "", () -> placePicked(idx));
            slot.size(SLOT, SLOT);
            add(slot).at(12, y);
            add(TextNode.of(SLOTS[i].getName().toLowerCase(Locale.ROOT)).at(12 + SLOT + 6, y + 2)
                    .color(0xFFB0B0B0).scale(0.85f).pickable(false));
            EquipmentSlot es = SLOTS[i];
            add(Toggle.of(46, "shown", !data.hiddenEquipment().contains(es),
                    v -> apply(data.withEquipmentHidden(es, !v)))).at(12 + SLOT + 6, y + 10);
        }

        // Picker: ∅ + the player's inventory grid (icons drawn by the screen).
        float gy = invGridY();
        add(TextNode.of("your inventory §8(click to pick — items are copied, not taken)").at(12, gy - 12)
                .color(0xFFB0B0B0).scale(0.8f).pickable(false));
        for (int i = 0; i < 36; i++) {
            int idx = i;
            float[] cell = invCell(i);
            Button b = Button.of(CELL, "", () -> { picked = picked == idx ? -2 : idx; refresh(); });
            b.size(CELL, CELL);
            add(b).at(cell[0], cell[1]);
            if (picked == i) add(Shapes.rect(cell[0], cell[1], CELL, CELL)
                    .stroke(Stroke.of(0xFF80FF80, 1.5f)).pickable(false));
        }
        Button none = Button.of(56, (picked == -1 ? "§a" : "") + "∅ clear", () -> { picked = picked == -1 ? -2 : -1; refresh(); });
        none.size(56, 16);
        add(none).at(12 + 9 * CELL + 8, gy);
        add(TextNode.of(picked == -2 ? "§8pick a stack (or ∅), then click an NPC slot"
                        : "§aclick an NPC slot to " + (picked == -1 ? "clear it" : "place the stack"))
                .at(12 + 9 * CELL + 8, gy + 22).scale(0.75f)
                .maxWidth((int) ((width - (12 + 9 * CELL + 20)) / 0.75f)).pickable(false));

        // Preview top-right, above the grid.
        float px = Math.max(150, width - (width - 160) / 3f - 10);
        float pw = width - px - 10, ph = gy - 40;
        previewLocal[0] = px; previewLocal[1] = 30; previewLocal[2] = pw; previewLocal[3] = ph;
        if (pw >= 40) add(Shapes.roundRect(px, 30, pw, ph, 4).fill(0xFF1B1D22).stroke(Stroke.of(0xFF3A4048, 1)));
    }

    private void placePicked(int slotIndex) {
        if (npc == null || picked == -2) return;
        DialogNetwork.INSTANCE.sendToServer(new EditorPayloads.SetNpcSlot(npc.getId(), SLOTS[slotIndex].ordinal(), picked));
    }

    private void apply(NpcData next) {
        if (npc == null) return;
        data = next;
        String json = NpcData.CODEC.encodeStart(net.ledok.npcsld.dialog.DialogManager.ops(), data).result()
                .map(DialogManager.GSON::toJson).orElse(null);
        if (json != null) DialogNetwork.INSTANCE.sendToServer(new EditorPayloads.UpdateNpc(npc.getId(), json));
    }
}
