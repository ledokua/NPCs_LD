package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.action.ActionType;
import net.ledok.npcsld.dialog.node.ActionNode;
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
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Popup editing one action of an Action node: its list title, its type and its parameters. */
public final class ActionEditor {
    private ActionEditor() {}

    /**
     * @param get reads the node's current entry list.
     * @param set applies a new list; the second argument is an undo-coalescing key (null = own step).
     */
    public static void open(VectorCanvas canvas, String nodeId, int index,
                            Supplier<List<ActionNode.Entry>> get, BiConsumer<List<ActionNode.Entry>, Object> set,
                            Runnable onClosed) {
        if (index < 0 || index >= get.get().size()) return;
        float w = Math.min(300, canvas.width() - 40);
        float h = Math.min(220, canvas.height() - 40);
        CanvasGroup popup = new CanvasGroup();
        popup.at((canvas.width() - w) / 2, (canvas.height() - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of("Action " + (index + 1) + " — " + nodeId).at(8, 8).color(0xFF7DF9FF).shadow(true));
        Runnable close = () -> { canvas.closePopups(); onClosed.run(); };
        popup.add(Button.of(16, "✕", close).size(16, 16)).at(w - 22, 6);

        Stack stack = Stack.vertical().spacing(4).padding(2);
        float inner = w - 16 - 10;
        Body body = new Body(canvas, stack, inner, index, get, set);
        body.build();
        ScrollPanel scroll = new ScrollPanel(w - 16, h - 52, stack);
        popup.add(scroll).at(8, 24);
        popup.add(Button.of(80, "Done", close).size(80, 16)).at(w - 88, h - 22);
        canvas.showPopup(null, popup);
    }

    /** Rebuildable form body (type changes swap the parameter fields). */
    private static final class Body {
        private final VectorCanvas canvas;
        private final Stack stack;
        private final float inner;
        private final int index;
        private final Supplier<List<ActionNode.Entry>> get;
        private final BiConsumer<List<ActionNode.Entry>, Object> set;

        Body(VectorCanvas canvas, Stack stack, float inner, int index, Supplier<List<ActionNode.Entry>> get,
             BiConsumer<List<ActionNode.Entry>, Object> set) {
            this.canvas = canvas;
            this.stack = stack;
            this.inner = inner;
            this.index = index;
            this.get = get;
            this.set = set;
        }

        private ActionNode.Entry entry() {
            List<ActionNode.Entry> list = get.get();
            return index < list.size() ? list.get(index) : ActionNode.Entry.of(Forms.defaultAction(Forms.actionTypes().get(0)));
        }

        private void update(ActionNode.Entry next, Object key) {
            List<ActionNode.Entry> list = new ArrayList<>(get.get());
            if (index < list.size()) {
                list.set(index, next);
                set.accept(list, key);
            }
        }

        void build() {
            stack.clear();
            ActionNode.Entry entry = entry();
            label("title (shown in the list; empty = type name)");
            TextField title = new TextField(inner, entry.title().orElse(""),
                    s -> update(entry().withTitle(s.isBlank() ? Optional.empty() : Optional.of(s)), "action:" + index + ":title"));
            title.size(inner, 16);
            stack.item(title);

            List<String> groups = Forms.actionGroups();
            String group = Forms.actionGroup(entry.action().type());
            if (groups.size() > 1) {
                label("from");
                Dropdown<String> from = new Dropdown<>(inner, groups, group, Component::literal, g -> {
                    List<ActionType<?>> in = Forms.actionTypes(g);
                    if (!in.isEmpty()) { update(entry().withAction(Forms.defaultAction(in.get(0))), null); build(); }
                });
                from.size(inner, 16);
                stack.item(from);
            }
            label("type");
            List<ActionType<?>> types = new java.util.ArrayList<>(Forms.actionTypes(group));
            if (!types.contains(entry.action().type())) types.add(entry.action().type()); // a type an addon registered outside the palette stays editable
            Dropdown<ActionType<?>> type = new Dropdown<>(inner, types, entry.action().type(),
                    t -> Component.literal(Forms.actionLabel(t)),
                    t -> { update(entry().withAction(Forms.defaultAction(t)), null); build(); });
            type.searchable(true);
            type.size(inner, 16);
            stack.item(type);

            Forms.Entry<? extends Action> formEntry = Forms.ACTIONS.get(entry.action().type());
            if (formEntry != null && formEntry.form().isPresent()) {
                @SuppressWarnings("unchecked") Forms.Form<Action> form = (Forms.Form<Action>) (Forms.Form<?>) formEntry.form().get();
                FormFields.build(canvas, stack, inner, form, () -> entry().action(),
                        (nv, key) -> update(entry().withAction(nv), key),
                        "action:" + index + ":", entry.action().type(), this::build);
                if (entry.action() instanceof net.ledok.npcsld.dialog.action.SetPoseAction
                        && net.minecraft.client.Minecraft.getInstance().screen instanceof GraphEditorScreen ges
                        && ges.npcUsesMobModel()) {
                    stack.item(net.ledok.vectorlib.client.canvas.TextNode
                            .of("⚠ this NPC renders as a mob — player-model poses won't show on it")
                            .color(0xFFFFD166).scale(0.75f).maxWidth((int) inner));
                }
            } else {
                label("raw JSON");
                TextField raw = new TextField(inner, Forms.toJson(Action.CODEC, entry.action()),
                        s -> Forms.fromJson(Action.CODEC, s).ifPresent(a -> update(entry().withAction(a), "action:" + index + ":json")));
                raw.size(inner, 16);
                stack.item(raw);
            }
            stack.layout();
        }

        private void label(String text) {
            stack.item(TextNode.of(text).color(0xFFB0B0B0).scale(0.8f));
        }
    }
}
