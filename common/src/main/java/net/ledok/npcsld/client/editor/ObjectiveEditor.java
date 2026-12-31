package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.ItemCondition;
import net.ledok.npcsld.quest.QuestObjective;
import net.ledok.npcsld.quest.QuestTexts;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;
import net.ledok.vectorlib.client.canvas.widget.Stack;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/** Popup editing one objective of a quest step: what is to be done, how it reads, and where. */
final class ObjectiveEditor {
    private final VectorCanvas canvas;
    private final Stack stack = Stack.vertical().spacing(4).padding(2);
    private final float inner;
    private final int index;
    private final Supplier<List<QuestObjective>> get;
    private final BiConsumer<List<QuestObjective>, Object> set;

    private ObjectiveEditor(VectorCanvas canvas, float inner, int index, Supplier<List<QuestObjective>> get, BiConsumer<List<QuestObjective>, Object> set) {
        this.canvas = canvas;
        this.inner = inner;
        this.index = index;
        this.get = get;
        this.set = set;
    }

    /** @param set applies a new list; the second argument is an undo-coalescing key (null = own step). */
    static void open(VectorCanvas canvas, String owner, int index, Supplier<List<QuestObjective>> get,
                     BiConsumer<List<QuestObjective>, Object> set, Runnable onClosed) {
        if (index < 0 || index >= get.get().size()) return;
        float w = Math.min(320, canvas.width() - 40), h = Math.min(330, canvas.height() - 24);
        CanvasGroup popup = new CanvasGroup();
        popup.at((canvas.width() - w) / 2, (canvas.height() - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of("Objective " + (index + 1) + " — " + owner).at(8, 8).color(0xFF7DF9FF).shadow(true));
        Runnable close = () -> { canvas.closePopups(); onClosed.run(); };
        popup.add(Button.of(16, "✕", close).size(16, 16)).at(w - 22, 6);
        ObjectiveEditor editor = new ObjectiveEditor(canvas, w - 26, index, get, set);
        editor.build();
        popup.add(new ScrollPanel(w - 16, h - 52, editor.stack)).at(8, 24);
        popup.add(Button.of(80, "Done", close).size(80, 16)).at(w - 88, h - 22);
        canvas.showPopup(null, popup);
    }

    private QuestObjective last = QuestObjective.of(Forms.defaultCondition(net.ledok.npcsld.dialog.condition.ConditionTypes.FLAG));

    /** The objective as it is now, or as it was last when it is no longer there. */
    private QuestObjective now() {
        List<QuestObjective> list = get.get();
        return index < list.size() ? last = list.get(index) : last;
    }

    private void edit(UnaryOperator<QuestObjective> change, Object key) {
        List<QuestObjective> list = new ArrayList<>(get.get());
        if (index >= list.size()) return;
        list.set(index, change.apply(list.get(index)));
        set.accept(list, key);
    }

    private void build() {
        stack.clear();
        QuestFields f = new QuestFields(stack, inner, () -> canvas, this::build);
        // The very form a condition has everywhere else, over a list of this one.
        Stack what = Stack.vertical().spacing(4);
        ConditionEditor.Body body = new ConditionEditor.Body(canvas, what, inner, 0, () -> List.of(now().condition()),
                (list, key) -> {
                    Condition c = list.get(0);
                    boolean other = c.type() != now().condition().type();
                    edit(o -> o.withCondition(c).withHandIn(o.handIn() && c instanceof ItemCondition), key);
                    if (other) build();
                }, stack::layout);
        body.build();
        stack.item(what);

        f.heading("How it reads");
        f.component("text (empty = made up from the above)", now().text().orElse(Component.empty()),
                c -> edit(o -> o.withText(c.getString().isBlank() ? Optional.empty() : Optional.of(c)), "objective:text"));
        Optional<Component> own = QuestTexts.describe(now().condition());
        if (own.isPresent()) f.note("made up: " + own.get().getString());
        else f.warn("nothing can be made up from this one: write a text");
        f.toggle("optional: the step doesn't wait for it", now().optional(), v -> edit(o -> o.withOptional(v), null));
        f.toggle("hidden until done", now().hidden(), v -> edit(o -> o.withHidden(v), null));
        if (now().condition() instanceof ItemCondition) {
            f.toggle("handed over bit by bit", now().handIn(), v -> edit(o -> o.withHandIn(v), null));
            f.note("With it, what was given stays given: use the action 'hand over quest items'. Without it, the player just has to carry them.");
        }
        f.text("id, for conditions that ask whether it was done", now().id().orElse(""),
                s -> edit(o -> o.withId(s.isBlank() ? Optional.empty() : Optional.of(s.trim())), "objective:id"));
        f.heading("Where");
        f.target("the way the journal shows", now().target(), true, t -> edit(o -> o.withTarget(t), "objective:target"));
        stack.layout();
    }
}
