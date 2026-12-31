package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.quest.QuestTarget;
import net.ledok.npcsld.util.Parse;
import net.ledok.npcsld.util.PlaceholderCatalog;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.ContextMenu;
import net.ledok.vectorlib.client.canvas.widget.Dropdown;
import net.ledok.vectorlib.client.canvas.widget.Stack;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.ledok.vectorlib.client.canvas.widget.Toggle;
import net.ledok.vectorlib.text.MarkdownText;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * The rows quest and reputation forms are made of, the same in the inspector, in popups and in the
 * {@link QuestStudioScreen}. Fields apply as they are typed in; only what changes the form's own shape rebuilds it.
 */
final class QuestFields {
    /** Runs a field's edit; a key other than null marks the keystrokes of one field, which are one undo step. */
    interface Typing { void edit(Object key, Runnable change); }

    private final Stack stack;
    private final float inner;
    private final Supplier<VectorCanvas> canvas;
    private final Runnable rebuild;
    private final Typing typing;

    QuestFields(Stack stack, float inner, Supplier<VectorCanvas> canvas, Runnable rebuild, Typing typing) {
        this.stack = stack;
        this.inner = inner;
        this.canvas = canvas;
        this.rebuild = rebuild;
        this.typing = typing;
        QuestLibrary.init();
    }

    QuestFields(Stack stack, float inner, Supplier<VectorCanvas> canvas, Runnable rebuild) {
        this(stack, inner, canvas, rebuild, (key, change) -> change.run());
    }

    float inner() { return inner; }
    Stack stack() { return stack; }
    VectorCanvas canvas() { return canvas.get(); }
    void rebuild() { rebuild.run(); }

    // ---------------------------------------------------------------- plain rows

    void heading(String text) { stack.gap(2); stack.item(TextNode.of(text).color(0xFFFFD98A).shadow(true).scale(0.9f)); }
    TextNode label(String text) {
        TextNode label = TextNode.of(text).color(FormFields.LABEL).scale(0.8f).maxWidth((int) inner);
        stack.item(label);
        return label;
    }
    void note(String text) { stack.item(TextNode.of(text).color(0xFF909090).scale(0.75f).maxWidth((int) inner)); }
    void warn(String text) { stack.item(TextNode.of("⚠ " + text).color(0xFFFFD166).scale(0.75f).maxWidth((int) inner)); }

    /** An edit made under a key of its own; without one it is an undo step by itself. */
    void edit(Object key, Runnable change) { if (key == null) change.run(); else typing.edit(key, change); }

    private TextField field(float width, String value, Consumer<String> set) {
        Object key = new Object();
        TextField f = new TextField(width, value, s -> typing.edit(key, () -> set.accept(s)));
        f.size(width, 16);
        return f;
    }

    TextField text(String label, String value, Consumer<String> set) {
        if (label != null) label(label);
        TextField f = field(inner, value, set);
        stack.item(f);
        return f;
    }

    void number(String label, int value, int min, int max, IntConsumer set) {
        text(label, String.valueOf(value), s -> set.accept(Math.max(min, Math.min(max, Parse.intOr(s, value)))))
                .filter(s -> s.isEmpty() || s.matches("-?\\d*"));
    }

    /** The same for what applies to the whole server at once: said when the author is done typing, not digit by digit. */
    void numberWhenDone(String label, int value, int min, int max, IntConsumer set) {
        label(label);
        TextField f = new TextField(inner, String.valueOf(value), null);
        f.size(inner, 16);
        f.filter(s -> s.isEmpty() || s.matches("-?\\d*"));
        int[] said = { value };
        Runnable done = () -> {
            int now = Math.max(min, Math.min(max, Parse.intOr(f.text(), said[0])));
            if (now != said[0]) set.accept(said[0] = now);
        };
        f.onSubmit(done).onFocusLost(done);
        stack.item(f);
    }

    void toggle(String label, boolean value, Consumer<Boolean> set) { stack.item(Toggle.of(inner, label, value, set)); }

    <T> Dropdown<T> choice(String label, List<T> options, T selected, Function<T, String> name, Consumer<T> set) {
        if (label != null) label(label);
        Dropdown<T> d = new Dropdown<>(inner, options, selected, t -> Component.literal(name.apply(t)), set);
        d.size(inner, 16);
        stack.item(d);
        return d;
    }

    Button button(String label, Runnable r) {
        Button b = Button.of(inner, label, r);
        b.size(inner, 16);
        stack.item(b);
        return b;
    }

    /** Buttons sharing one line. */
    void buttons(Object... labelsAndRunnables) {
        int n = labelsAndRunnables.length / 2;
        Stack row = Stack.horizontal().spacing(2);
        float w = (inner - 2 * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            Button b = Button.of(w, (String) labelsAndRunnables[i * 2], (Runnable) labelsAndRunnables[i * 2 + 1]);
            b.size(w, 16);
            row.item(b);
        }
        stack.item(row);
    }

    /** An id with a "…" button for the searchable picker. */
    TextField resource(String label, String value, List<String> options, Consumer<String> set) {
        if (label != null) label(label);
        Stack row = Stack.horizontal().spacing(2);
        TextField f = field(inner - 18, value, set);
        row.item(f);
        Button pick = Button.of(16, "…", null);
        pick.onClick(() -> SuggestionPicker.open(canvas(), label == null ? "Pick" : label, options, s -> { f.text(s); set.accept(s); }));
        pick.size(16, 16);
        row.item(pick);
        stack.item(row);
        return f;
    }

    /** The same for what must be an id: anything else is not taken over, and the label says so in red. */
    private void id(String label, Optional<ResourceLocation> value, List<String> options, boolean optional, Consumer<Optional<ResourceLocation>> set) {
        TextNode name = label(label);
        resource(null, value.map(Object::toString).orElse(""), options, s -> {
            Optional<ResourceLocation> id = Optional.ofNullable(ResourceLocation.tryParse(s.trim())).filter(r -> !r.getPath().isEmpty());
            boolean fine = id.isPresent() || optional && s.isBlank();
            name.color(fine ? FormFields.LABEL : FormFields.WRONG);
            if (fine) set.accept(id);
        });
    }

    void ids(String label, List<String> value, List<String> options, Consumer<List<String>> set) {
        label(label);
        String names = String.join(", ", value.stream().map(id -> Optional.ofNullable(SuggestionPicker.label(options, id)).orElse(id)).toList());
        Button pick = Button.of(inner, value.isEmpty() ? "(none) — pick…" : names + " …", null);
        pick.align(TextNode.Align.LEFT);
        pick.secondary(Component.empty()).tooltipWhenCut(true); // a second column, if only an empty one, has the label cut
        pick.onClick(() -> SuggestionPicker.openMulti(canvas(), label, options, value, chosen -> { set.accept(chosen); rebuild.run(); }));
        pick.size(inner, 16);
        stack.item(pick);
    }

    void item(String label, String value, Consumer<String> set) {
        label(label);
        Stack row = Stack.horizontal().spacing(2);
        TextField f = field(inner - 38, value, set);
        row.item(f);
        Button pick = Button.of(36, "pick", null);
        pick.onClick(() -> {
            var mc = Minecraft.getInstance();
            mc.setScreen(new ItemPickScreen(mc.screen, id -> { f.text(id.toString()); set.accept(id.toString()); }, null, null));
        });
        pick.size(36, 16);
        row.item(pick);
        stack.item(row);
    }

    /** A text as Markdown, or as JSON when Markdown can't express it. */
    void component(String label, Component value, Consumer<Component> set) {
        Optional<String> markdown = MarkdownText.serialize(value);
        if (markdown.isEmpty()) {
            text(label + " (JSON text component)", Forms.toJson(ComponentSerialization.CODEC, value),
                    s -> Forms.fromJson(ComponentSerialization.CODEC, s).ifPresent(set));
            return;
        }
        label(label);
        Stack row = Stack.horizontal().spacing(2);
        TextField f = field(inner - 18, markdown.get(), s -> set.accept(MarkdownText.parse(s)));
        row.item(f);
        Button edit = Button.of(16, "✎", null);
        edit.onClick(() -> TextEditor.open(canvas(), "Edit " + label, MarkdownText.parse(f.text()), PlaceholderCatalog.Scope.MESSAGE, c -> {
            f.text(MarkdownText.serialize(c).orElseGet(() -> MarkdownText.escape(c.getString())));
            set.accept(c);
        }));
        edit.size(16, 16);
        row.item(edit);
        stack.item(row);
    }

    /** One line of at most this width. */
    String fit(String s, float width) {
        var font = Minecraft.getInstance().font;
        return font.width(s) <= width ? s : font.plainSubstrByWidth(s, (int) width - font.width("…")) + "…";
    }

    // ---------------------------------------------------------------- times

    /** Seconds as people write them: 90s, 20m, 1h 30m, 1d. */
    static String duration(int seconds) {
        if (seconds == 0) return "0";
        StringBuilder b = new StringBuilder();
        int[] size = { 86400, 3600, 60, 1 };
        String unit = "dhms";
        for (int i = 0, left = seconds; i < 4; i++) {
            if (left / size[i] > 0) b.append(b.isEmpty() ? "" : " ").append(left / size[i]).append(unit.charAt(i));
            left %= size[i];
        }
        return b.toString();
    }

    /** The same read back; a bare number is seconds. Empty when it makes no sense. */
    static Optional<Integer> duration(String s) {
        String t = s.trim().toLowerCase(Locale.ROOT);
        if (!t.matches("(\\d{1,9}\\s*[dhms]?\\s*)+")) return Optional.empty();
        var m = java.util.regex.Pattern.compile("(\\d+)\\s*([dhms]?)").matcher(t);
        long sum = 0;
        while (m.find()) {
            sum += Long.parseLong(m.group(1)) * switch (m.group(2)) { case "d" -> 86400L; case "h" -> 3600L; case "m" -> 60L; default -> 1L; };
        }
        return Optional.of((int) Math.min(Integer.MAX_VALUE, sum));
    }

    void duration(String label, int seconds, IntConsumer set) {
        text(label + "  (90s, 20m, 1h 30m, 1d)", duration(seconds), s -> duration(s).ifPresent(set::accept))
                .filter(s -> s.matches("[0-9dhmsDHMS ]*"));
    }

    // ---------------------------------------------------------------- a place

    private enum Where {
        NOWHERE("not set"), SPOT("a place in the world"), NPC("one particular NPC"), DIALOG("whoever speaks a dialog");
        final String label;
        Where(String label) { this.label = label; }
        static Where of(Optional<QuestTarget> t) {
            return t.map(x -> x.npc().isPresent() ? NPC : x.dialog().isPresent() ? DIALOG : SPOT).orElse(NOWHERE);
        }
    }

    /** @param optional whether it may be left out */
    void target(String label, Optional<QuestTarget> value, boolean optional, Consumer<Optional<QuestTarget>> set) {
        QuestTarget[] now = { value.orElse(null) };
        Consumer<QuestTarget> put = t -> { now[0] = t; set.accept(Optional.ofNullable(t)); };
        List<Where> ways = new ArrayList<>(List.of(Where.values()));
        if (!optional) ways.remove(Where.NOWHERE);
        choice(label, ways, Where.of(value), w -> w.label, w -> {
            double radius = now[0] == null ? QuestTarget.DEFAULT_RADIUS : now[0].radius();
            put.accept(switch (w) {
                case NOWHERE -> null;
                case SPOT -> here(radius);
                case NPC -> QuestTarget.npc(attached().or(() -> QuestLibrary.npcs().keySet().stream().findFirst().map(UUID::fromString))
                        .orElse(new UUID(0, 0))).withRadius(radius);
                case DIALOG -> QuestTarget.speaker(GraphEditorScreen.openDialog().orElse(ResourceLocation.fromNamespaceAndPath("world", "dialog"))).withRadius(radius);
            });
            rebuild.run();
        });
        if (now[0] == null) return;
        QuestTarget t = now[0];
        if (t.npc().isPresent()) {
            String id = t.npc().get().toString();
            Button pick = button(QuestLibrary.npcs().containsKey(id) ? QuestLibrary.npcLabel(id) : "(pick an NPC)", null);
            pick.onClick(() -> SuggestionPicker.open(canvas(), "NPC", List.of("@quest_npcs"), s -> {
                put.accept(QuestTarget.npc(UUID.fromString(s)).withRadius(now[0].radius()));
                rebuild.run();
            }));
            attached().filter(u -> !u.toString().equals(id)).ifPresent(u ->
                    button("This NPC", () -> { put.accept(QuestTarget.npc(u).withRadius(now[0].radius())); rebuild.run(); }));
        } else if (t.dialog().isPresent()) {
            id("the dialog", t.dialog(), List.of("@dialogs"), false, r -> put.accept(QuestTarget.speaker(r.orElseThrow()).withRadius(now[0].radius())));
        } else {
            Stack row = Stack.horizontal().spacing(2);
            float w = (inner - 4) / 3;
            double[] at = { t.x().orElse(0.0), t.y().orElse(0.0), t.z().orElse(0.0) };
            for (int i = 0; i < 3; i++) {
                int axis = i;
                TextField f = field(w, trim(at[i]), s -> {
                    at[axis] = Parse.doubleOr(s, at[axis]);
                    put.accept(QuestTarget.at(at[0], at[1], at[2], now[0].dimension(), now[0].radius()));
                });
                f.filter(s -> s.matches("-?\\d*\\.?\\d*"));
                row.item(f);
            }
            stack.item(row);
            buttons("Where I stand", (Runnable) () -> { put.accept(here(now[0].radius())); rebuild.run(); },
                    "What I look at", (Runnable) () -> { put.accept(looked(now[0].radius())); rebuild.run(); });
            id("dimension (empty = overworld)", t.dimension(), List.of("@dimensions"), true, d ->
                    put.accept(QuestTarget.at(at[0], at[1], at[2], d, now[0].radius())));
        }
        text("how near is there, in blocks", trim(t.radius()), s -> put.accept(now[0].withRadius(Math.max(0.5, Math.min(1024, Parse.doubleOr(s, now[0].radius()))))))
                .filter(s -> s.matches("\\d*\\.?\\d*"));
    }

    private static String trim(double d) { return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(Math.round(d * 100) / 100.0); }

    private static Optional<UUID> attached() { return GraphEditorScreen.openNpc().map(n -> n.getUUID()); }

    private static QuestTarget here(double radius) {
        var p = Minecraft.getInstance().player;
        if (p == null) return QuestTarget.at(0, 64, 0, Optional.empty(), radius);
        return QuestTarget.at(p.getBlockX(), p.getBlockY(), p.getBlockZ(), dimension(p.level()), radius);
    }

    private static QuestTarget looked(double radius) {
        var p = Minecraft.getInstance().player;
        if (p != null && p.pick(128, 1, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            var pos = hit.getBlockPos();
            return QuestTarget.at(pos.getX(), pos.getY(), pos.getZ(), dimension(p.level()), radius);
        }
        return here(radius);
    }

    private static Optional<ResourceLocation> dimension(Level level) {
        return level.dimension() == Level.OVERWORLD ? Optional.empty() : Optional.of(level.dimension().location());
    }

    // ---------------------------------------------------------------- whose regard changes

    void reputations(String label, Map<ResourceLocation, Integer> value, Consumer<Map<ResourceLocation, Integer>> set) {
        label(label);
        Map<ResourceLocation, Integer> now = new LinkedHashMap<>(value);
        Runnable put = () -> set.accept(new LinkedHashMap<>(now));
        if (now.isEmpty()) note("(nobody's)");
        for (ResourceLocation id : List.copyOf(now.keySet())) {
            Stack row = Stack.horizontal().spacing(2);
            float w = inner - 48 - 2 - 18;
            Button who = Button.of(w, QuestLibrary.reputationTitle(id.toString()), null);
            who.align(TextNode.Align.LEFT);
            who.secondary(Component.empty()).tooltipWhenCut(true);
            who.size(w, 16);
            who.onClick(() -> SuggestionPicker.open(canvas(), "Reputation", List.of("@reputations"), s -> {
                int points = now.remove(id);
                now.put(ResourceLocation.parse(s), points);
                put.run();
                rebuild.run();
            }));
            row.item(who);
            TextField points = field(48, String.valueOf(now.get(id)), s -> { now.put(id, Parse.intOr(s, now.get(id))); put.run(); });
            points.filter(s -> s.matches("-?\\d{0,7}"));
            row.item(points);
            Button remove = Button.of(16, "✕", () -> { now.remove(id); put.run(); rebuild.run(); });
            remove.size(16, 16);
            row.item(remove);
            stack.item(row);
            QuestLibrary.Rep rep = QuestLibrary.reputations().get(id.toString());
            if (rep == null) { warn("no reputation is called " + id); continue; }
            String heard = String.join(", ", rep.definition().ties().stream().filter(t -> t.of(now.get(id)) != 0)
                    .map(t -> QuestLibrary.reputationTitle(t.reputation().toString()) + " " + signed(t.of(now.get(id)))).toList());
            if (!heard.isEmpty()) note("and with it: " + heard);
        }
        Button add = button("+ add reputation", null);
        add.onClick(() -> SuggestionPicker.open(canvas(), "Reputation", List.of("@reputations"), s -> {
            now.putIfAbsent(ResourceLocation.parse(s), 25);
            put.run();
            rebuild.run();
        }));
        if (QuestLibrary.reputations().isEmpty()) note("There are none yet: make one under Quests ▸ Reputation.");
    }

    static String signed(int n) { return n > 0 ? "+" + n : String.valueOf(n); }

    // ---------------------------------------------------------------- conditions

    /** A list of conditions that must all hold, each edited in its own popup. */
    void conditions(String owner, Supplier<List<Condition>> get, BiConsumer<List<Condition>, Object> set) {
        EntryListWidget<Condition> list = new EntryListWidget<>(inner, get, (l, key) -> { set.accept(l, key); if (key == null) rebuild.run(); },
                c -> Forms.conditionLabel(c.type()), i -> ConditionEditor.open(canvas(), owner, i, get, set, rebuild), "(always)", owner + ":reorder");
        stack.item(list);
        Button add = button("+ add condition ▾", null);
        add.onClick(() -> typeMenu(type -> {
            List<Condition> next = new ArrayList<>(get.get());
            next.add(Forms.defaultCondition(type));
            set.accept(next, null);
            ConditionEditor.open(canvas(), owner, next.size() - 1, get, set, rebuild);
        }, t -> !Forms.OBJECTIVE_ONLY.contains(t) && net.ledok.npcsld.quest.QuestChecks.canAlwaysBeAsked(Forms.defaultCondition(t))).open(canvas(), add.localToRoot(0, 16)[0], add.localToRoot(0, 16)[1], add));
    }

    /** Every condition, by the mod it comes from. */
    static ContextMenu typeMenu(Consumer<net.ledok.npcsld.dialog.condition.ConditionType<?>> pick,
                                java.util.function.Predicate<net.ledok.npcsld.dialog.condition.ConditionType<?>> offered) {
        ContextMenu menu = ContextMenu.create().width(180);
        List<String> groups = Forms.conditionGroups();
        for (String group : groups) {
            Supplier<ContextMenu> sub = () -> {
                ContextMenu m = ContextMenu.create().width(180);
                for (var t : Forms.conditionTypes(group)) if (offered.test(t)) m.item(Forms.conditionLabel(t), () -> pick.accept(t));
                return m;
            };
            if (groups.size() == 1) return sub.get();
            menu.submenu(group, sub);
        }
        return menu;
    }
}
