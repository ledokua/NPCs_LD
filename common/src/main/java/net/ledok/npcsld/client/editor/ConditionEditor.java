package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.ConditionType;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.Dropdown;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;
import net.ledok.vectorlib.client.canvas.widget.Stack;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Popup editing one condition of a Wait For node's list: its type and its parameters. */
public final class ConditionEditor {
    private ConditionEditor() {}

    /**
     * @param get reads the node's current condition list.
     * @param set applies a new list; the second argument is an undo-coalescing key (null = own step).
     */
    public static void open(VectorCanvas canvas, String nodeId, int index,
                            Supplier<List<Condition>> get, BiConsumer<List<Condition>, Object> set,
                            Runnable onClosed) {
        if (index < 0 || index >= get.get().size()) return;
        float w = Math.min(300, canvas.width() - 40);
        float h = Math.min(220, canvas.height() - 40);
        CanvasGroup popup = new CanvasGroup();
        popup.at((canvas.width() - w) / 2, (canvas.height() - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of("Condition " + (index + 1) + " — " + nodeId).at(8, 8).color(0xFF7DF9FF).shadow(true));
        Runnable close = () -> { canvas.closePopups(); onClosed.run(); };
        popup.add(Button.of(16, "✕", close).size(16, 16)).at(w - 22, 6);

        Stack stack = Stack.vertical().spacing(4).padding(2);
        float inner = w - 16 - 10;
        Body body = new Body(canvas, stack, inner, index, get, set, () -> {});
        body.build();
        ScrollPanel scroll = new ScrollPanel(w - 16, h - 52, stack);
        popup.add(scroll).at(8, 24);
        popup.add(Button.of(80, "Done", close).size(80, 16)).at(w - 88, h - 22);
        canvas.showPopup(null, popup);
    }

    /** Rebuildable form body (type changes swap the parameter fields). */
    static final class Body {
        private final VectorCanvas canvas;
        private final Stack stack;
        private final float inner;
        private final int index;
        private final Supplier<List<Condition>> get;
        private final BiConsumer<List<Condition>, Object> set;
        private final Runnable onBuilt;

        /** @param onBuilt after every rebuild, for a form that holds this one */
        Body(VectorCanvas canvas, Stack stack, float inner, int index, Supplier<List<Condition>> get,
             BiConsumer<List<Condition>, Object> set, Runnable onBuilt) {
            this.canvas = canvas;
            this.stack = stack;
            this.inner = inner;
            this.index = index;
            this.get = get;
            this.set = set;
            this.onBuilt = onBuilt;
        }

        private Condition condition() {
            List<Condition> list = get.get();
            return index < list.size() ? list.get(index) : Forms.defaultCondition(ConditionTypes.FLAG);
        }

        private void update(Condition next, Object key) {
            List<Condition> list = new ArrayList<>(get.get());
            if (index < list.size()) {
                list.set(index, next);
                set.accept(list, key);
            }
        }

        void build() {
            stack.clear();
            Condition cond = condition();
            List<String> groups = Forms.conditionGroups();
            String group = Forms.conditionGroup(cond.type());
            if (groups.size() > 1) {
                FormFields.label(stack, "from");
                Dropdown<String> from = new Dropdown<>(inner, groups, group, Component::literal, g -> {
                    List<ConditionType<?>> in = Forms.conditionTypes(g);
                    if (!in.isEmpty()) { update(Forms.defaultCondition(in.get(0)), null); build(); }
                });
                from.size(inner, 16);
                stack.item(from);
            }
            FormFields.label(stack, "type");
            List<ConditionType<?>> types = new ArrayList<>(Forms.conditionTypes(group));
            if (!types.contains(cond.type())) types.add(cond.type()); // a type an addon registered outside the palette stays editable
            Dropdown<ConditionType<?>> type = new Dropdown<>(inner, types, cond.type(),
                    t -> Component.literal(Forms.conditionLabel(t)),
                    t -> { update(Forms.defaultCondition(t), null); build(); });
            type.searchable(true);
            type.size(inner, 16);
            stack.item(type);

            Forms.Entry<? extends Condition> formEntry = Forms.CONDITIONS.get(cond.type());
            if (formEntry != null && formEntry.form().isPresent()) {
                @SuppressWarnings("unchecked") Forms.Form<Condition> form = (Forms.Form<Condition>) (Forms.Form<?>) formEntry.form().get();
                FormFields.build(canvas, stack, inner, form, this::condition, this::update,
                        "waitcond:" + index + ":", cond.type(), this::build);
            } else {
                FormFields.label(stack, "raw JSON");
                TextField raw = new TextField(inner, Forms.toJson(net.ledok.npcsld.dialog.condition.UnreadableCondition.KEEPING, cond),
                        s -> Forms.fromJson(Condition.CODEC, s).ifPresent(c -> update(c, "waitcond:" + index + ":json")));
                raw.size(inner, 16);
                stack.item(raw);
            }
            stack.layout();
            onBuilt.run();
        }
    }
}
