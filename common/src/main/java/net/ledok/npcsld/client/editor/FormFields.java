package net.ledok.npcsld.client.editor;

import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.Dropdown;
import net.ledok.vectorlib.client.canvas.widget.Stack;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.ledok.vectorlib.client.canvas.widget.Toggle;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Renders a {@link Forms.Form}'s fields into a popup's stack; shared by the action and condition editors. */
final class FormFields {
    private FormFields() {}

    /**
     * @param get       reads the value being edited, fresh from the model, so successive edits compose.
     * @param update    applies a new value; the second argument is an undo-coalescing key (null = own step).
     * @param keyPrefix prepended to the field label to form each field's coalescing key.
     * @param typeKey   the value's type, for the item picker's stack-apply and tag support.
     * @param rebuild   reruns the popup body after an edit that changes other fields too (item picker data).
     */
    static <T> void build(VectorCanvas canvas, Stack stack, float inner, Forms.Form<T> form,
                          Supplier<T> get, BiConsumer<T, Object> update, String keyPrefix,
                          Object typeKey, Runnable rebuild) {
        T value = get.get();
        for (Forms.Field<T> f : form.fields()) {
            String key = keyPrefix + f.label();
            Consumer<String> apply = s -> update.accept(f.set().apply(get.get(), s), key);
            switch (f.kind()) {
                case ENUM -> {
                    label(stack, f.label());
                    List<String> opts = SuggestionPicker.resolve(f.options());
                    Dropdown<String> d = new Dropdown<>(inner, opts, f.get().apply(value), Component::literal, apply);
                    if (opts.size() > 8) d.searchable(true);
                    d.size(inner, 16);
                    stack.item(d);
                }
                case RESOURCE -> {
                    TextNode name = label(stack, f.label());
                    // Red while the field holds something that was not taken over: the value from before still stands.
                    Consumer<String> put = s -> { apply.accept(s); name.color(taken(s, f.get().apply(get.get())) ? LABEL : WRONG); };
                    if (f.options().isEmpty()) {
                        TextField t = new TextField(inner, f.get().apply(value), put);
                        t.size(inner, 16);
                        stack.item(t);
                    } else {
                        Stack row = Stack.horizontal().spacing(2);
                        TextField t = new TextField(inner - 18, f.get().apply(value), put);
                        t.size(inner - 18, 16);
                        row.item(t);
                        Button pick = Button.of(16, "…", null);
                        pick.onClick(() -> SuggestionPicker.open(canvas, f.label(), f.options(),
                                s -> { t.text(s); put.accept(s); }));
                        pick.size(16, 16);
                        row.item(pick);
                        stack.item(row);
                    }
                }
                case LIST -> {
                    label(stack, f.label());
                    List<String> items = SuggestionPicker.splitList(f.get().apply(value));
                    StringBuilder summary = new StringBuilder();
                    for (int i = 0; i < Math.min(3, items.size()); i++) {
                        String name = SuggestionPicker.label(f.options(), items.get(i));
                        summary.append(i > 0 ? ", " : "").append(name != null ? name : items.get(i));
                    }
                    if (items.size() > 3) summary.append(" +").append(items.size() - 3);
                    Button pick = Button.of(inner,
                            items.isEmpty() ? "(none) — pick…" : items.size() + " selected: " + summary + " …", null);
                    pick.align(TextNode.Align.LEFT);
                    pick.onClick(() -> SuggestionPicker.openMulti(canvas, f.label(), f.options(),
                            SuggestionPicker.splitList(f.get().apply(get.get())),
                            chosen -> { apply.accept(SuggestionPicker.joinList(chosen)); rebuild.run(); }));
                    pick.size(inner, 16);
                    stack.item(pick);
                }
                case COMPONENT -> {
                    String json = f.get().apply(value);
                    java.util.Optional<String> markdown = Forms.fromJson(net.minecraft.network.chat.ComponentSerialization.CODEC, json)
                            .flatMap(net.ledok.vectorlib.text.MarkdownText::serialize);
                    if (markdown.isEmpty()) {
                        // Markdown can't express it (a translation, click events…): edit the JSON component.
                        label(stack, f.label() + " (JSON text component)");
                        TextField t = new TextField(inner, json, apply);
                        t.size(inner, 16);
                        stack.item(t);
                        break;
                    }
                    Consumer<String> applyMarkdown = s -> apply.accept(Forms.toJson(net.minecraft.network.chat.ComponentSerialization.CODEC,
                            net.ledok.vectorlib.text.MarkdownText.parse(s)));
                    label(stack, f.label());
                    Stack row = Stack.horizontal().spacing(2);
                    TextField t = new TextField(inner - 18, markdown.get(), applyMarkdown);
                    t.size(inner - 18, 16);
                    row.item(t);
                    Button edit = Button.of(16, "✎", null);
                    // Component form fields are message action texts (the only kind there is).
                    edit.onClick(() -> TextEditor.open(canvas, "Edit " + f.label(),
                            net.ledok.vectorlib.text.MarkdownText.parse(t.text()),
                            net.ledok.npcsld.util.PlaceholderCatalog.Scope.MESSAGE, comp -> {
                                String s = net.ledok.vectorlib.text.MarkdownText.serialize(comp)
                                        .orElseGet(() -> net.ledok.vectorlib.text.MarkdownText.escape(comp.getString()));
                                t.text(s);
                                applyMarkdown.accept(s);
                            }));
                    edit.size(16, 16);
                    row.item(edit);
                    stack.item(row);
                }
                case TARGET -> new QuestFields(stack, inner, () -> canvas, rebuild).target(f.label(),
                        Forms.fromJson(net.ledok.npcsld.quest.QuestTarget.CODEC, f.get().apply(value)), f.options().contains("optional"),
                        t -> apply.accept(t.map(x -> Forms.toJson(net.ledok.npcsld.quest.QuestTarget.CODEC, x)).orElse("")));
                case BOOL -> stack.item(Toggle.of(inner, f.label(),
                        Boolean.parseBoolean(f.get().apply(value)), b -> apply.accept(String.valueOf(b))));
                case ITEM -> {
                    label(stack, f.label());
                    Stack row = Stack.horizontal().spacing(2);
                    TextField t = new TextField(inner - 38, f.get().apply(value), apply);
                    t.size(inner - 38, 16);
                    row.item(t);
                    Button pick = Button.of(36, "pick", null);
                    pick.onClick(() -> {
                        Forms.StackApply fn = Forms.stackApply(typeKey);
                        java.util.function.Consumer<net.minecraft.world.item.ItemStack> onStack = fn == null ? null
                                : s -> {
                                    @SuppressWarnings("unchecked") T nv = (T) fn.apply(get.get(), s);
                                    update.accept(nv, null);
                                    rebuild.run();
                                };
                        java.util.function.Consumer<net.minecraft.tags.TagKey<net.minecraft.world.item.Item>> onTag =
                                Forms.supportsTags(typeKey)
                                        ? tag -> { String v = "#" + tag.location(); t.text(v); apply.accept(v); } : null;
                        var mc = net.minecraft.client.Minecraft.getInstance();
                        mc.setScreen(new ItemPickScreen(mc.screen,
                                id -> { t.text(id.toString()); apply.accept(id.toString()); }, onStack, onTag));
                    });
                    pick.size(36, 16);
                    row.item(pick);
                    stack.item(row);
                }
                case JSON -> {
                    TextNode name = label(stack, f.label());
                    Consumer<String> put = s -> { apply.accept(s); name.color(Forms.readable(f, get.get(), s) ? LABEL : WRONG); };
                    Stack row = Stack.horizontal().spacing(2);
                    TextField t = new TextField(inner - 18, f.get().apply(value), put);
                    t.size(inner - 18, 16);
                    row.item(t);
                    Button edit = Button.of(16, "✎", null);
                    edit.onClick(() -> JsonTextEditor.open(canvas, f.label(), t.text(),
                            s -> { t.text(s); put.accept(s); }));
                    edit.size(16, 16);
                    row.item(edit);
                    stack.item(row);
                }
                default -> {
                    label(stack, f.label());
                    TextField t = new TextField(inner, f.get().apply(value), apply);
                    if (f.kind() == Forms.Field.Kind.INT || f.kind() == Forms.Field.Kind.FLOAT) {
                        t.filter(s -> s.isEmpty() || s.matches("-?\\d*\\.?\\d*"));
                    }
                    t.size(inner, 16);
                    stack.item(t);
                }
            }
        }
    }

    static TextNode label(Stack stack, String text) {
        TextNode label = TextNode.of(text).color(LABEL).scale(0.8f);
        stack.item(label);
        return label;
    }

    static final int LABEL = 0xFFB0B0B0, WRONG = 0xFFFF8080;

    /** Whether what was typed was taken over; an id may have got its namespace on the way. */
    private static boolean taken(String typed, String now) {
        return typed.trim().replace("minecraft:", "").equals(now.trim().replace("minecraft:", ""));
    }
}
