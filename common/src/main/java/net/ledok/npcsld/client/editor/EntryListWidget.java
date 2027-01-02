package net.ledok.npcsld.client.editor;

import net.ledok.vectorlib.client.canvas.Rect;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.Widget;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * A reorderable entry list shown directly in the inspector: one row per entry with a ≡ handle (hold
 * and drag up or down to reorder — the grabbed row is highlighted), the label, Edit and ✕. Backs the
 * Action node's actions and the Wait For node's conditions.
 */
public final class EntryListWidget<T> extends Widget {
    private static final float ROW = 18, HANDLE = 16;

    private final Supplier<List<T>> get;
    private final BiConsumer<List<T>, Object> set;
    private final Function<T, String> label;
    private final IntConsumer onEdit;
    private final String emptyText;
    private final String reorderKey;
    private int dragIndex = -1;

    /**
     * @param set        applies a new list; the second argument is an undo-coalescing key (null = own step).
     * @param reorderKey the coalescing key for drag-reorder edits, so one drag is one undo step.
     */
    public EntryListWidget(float width, Supplier<List<T>> get, BiConsumer<List<T>, Object> set,
                           Function<T, String> label, IntConsumer onEdit, String emptyText, String reorderKey) {
        super(width, ROW);
        this.get = get;
        this.set = set;
        this.label = label;
        this.onEdit = onEdit;
        this.emptyText = emptyText;
        this.reorderKey = reorderKey;
        refresh();
    }

    @Override
    public Rect bounds() { return new Rect(0, 0, width, height); }

    @Override public void onHoverChanged(boolean hovered) { this.hovered = hovered; }
    @Override public void onFocusChanged(boolean focused) { this.focused = focused; }

    @Override
    protected void rebuild() {
        List<T> entries = get.get();
        float y = 0;
        if (entries.isEmpty()) {
            add(TextNode.of("§8" + emptyText).at(2, 4).scale(0.85f).pickable(false));
            y = ROW;
        }
        for (int i = 0; i < entries.size(); i++) {
            int idx = i;
            boolean dragged = dragIndex == i;
            add(Shapes.roundRect(0, y + 0.5f, width, ROW - 2, 2)
                    .fill(dragged ? 0xFF3A5068 : 0xFF2C313A)
                    .stroke(dragged ? Stroke.of(0xFF7DF9FF, 1.2f) : Stroke.of(0xFF15181D, 1)));
            for (int l = 0; l < 3; l++) {
                add(Shapes.rect(4, y + 5.5f + l * 3, 8, 1.5f).fill(dragged ? 0xFFFFFFFF : 0xFF909090).pickable(false));
            }
            add(TextNode.of((i + 1) + ". §f" + label.apply(entries.get(i))).at(HANDLE + 2, y + 5)
                    .scale(0.95f).color(0xFFC8C8C8).maxWidth((int) (width - HANDLE - 52)).ellipsis(true).pickable(false));
            Button edit = Button.of(30, "Edit", () -> onEdit.accept(idx));
            edit.size(30, 14);
            add(edit).at(width - 50, y + 1.5f);
            Button remove = Button.of(16, "✕", () -> {
                List<T> next = new ArrayList<>(get.get());
                if (idx < next.size()) next.remove(idx);
                set.accept(next, null);
                refresh();
            });
            remove.size(16, 14);
            add(remove).at(width - 18, y + 1.5f);
            y += ROW;
        }
        add(Shapes.rect(0, y, 1, 1).fill(0)); // extend bounds
        this.height = y;
    }

    // ---------------------------------------------------------------- drag to reorder

    @Override
    public boolean onMouseDown(float x, float y, int button) {
        if (button != 0 || x > HANDLE) return false;
        int row = (int) (y / ROW);
        if (row < 0 || row >= get.get().size()) return false;
        dragIndex = row;
        refresh();
        return true;
    }

    @Override
    public void onMouseDrag(float x, float y, float dx, float dy, int button) {
        if (dragIndex < 0) return;
        List<T> entries = get.get();
        int target = Math.max(0, Math.min(entries.size() - 1, (int) (y / ROW)));
        if (target != dragIndex && dragIndex < entries.size()) {
            List<T> next = new ArrayList<>(entries);
            T moved = next.remove(dragIndex);
            next.add(target, moved);
            set.accept(next, reorderKey);
            dragIndex = target;
            refresh();
        }
    }

    @Override
    public void onMouseUp(float x, float y, int button) {
        if (dragIndex < 0) return;
        dragIndex = -1;
        refresh();
    }

    @Override
    public Cursor cursor() { return dragIndex >= 0 ? Cursor.MOVE : Cursor.DEFAULT; }
}
