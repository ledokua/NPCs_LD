package net.ledok.npcsld.client.editor;

import com.google.gson.JsonObject;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.node.QuestStartNode;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.client.quest.QuestBranches;
import net.ledok.npcsld.client.quest.QuestMapView;
import net.ledok.npcsld.network.EditorPayloads;
import net.ledok.npcsld.quest.QuestSettings;
import net.ledok.npcsld.reputation.Reputation;
import net.ledok.npcsld.util.Parse;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.ContextMenu;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;
import net.ledok.vectorlib.client.canvas.widget.Stack;
import net.ledok.vectorlib.client.canvas.widget.TabBar;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.ledok.vectorlib.client.presentation.CanvasScreen;
import net.ledok.vectorlib.client.presentation.Placement;
import net.ledok.vectorlib.text.MarkdownText;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Quests seen whole, however many dialogs they are spread over: every step and ending with a way to its node, what is
 * wrong, and buttons to try it on oneself. Beside it the reputations and the server's settings for all of it.
 */
public final class QuestStudioScreen extends CanvasScreen {
    private static final float TOOLBAR = 24, STATUS = 14;

    private enum Tab {
        QUESTS("Quests"), MAP("Map"), REPUTATION("Reputation"), SETTINGS("Settings");
        final String label;
        Tab(String label) { this.label = label; }
    }

    private final @Nullable Screen parent;
    private final CanvasGroup body = new CanvasGroup();
    private final TextNode status = TextNode.of("").scale(0.8f);
    private final TabBar<Tab> tabs;
    private Tab tab;

    private String filter = "";
    private @Nullable String quest;
    private @Nullable String reputation;
    private static final QuestMapView.Camera CAMERA = new QuestMapView.Camera();
    /** The dialog open underneath was changed from here: it has to be read again. */
    private boolean stale;
    /** Reputations changed here and not saved yet. */
    private final Map<String, Reputation> drafts = new LinkedHashMap<>();
    private @Nullable QuestSettings settings;
    private @Nullable ScrollPanel list, detail;

    static void open(@Nullable Screen parent, String tab) {
        Tab at = Tab.QUESTS;
        for (Tab t : Tab.values()) if (t.name().equalsIgnoreCase(tab)) at = t;
        Minecraft.getInstance().setScreen(new QuestStudioScreen(parent instanceof QuestStudioScreen s ? s.parent : parent, at, null));
    }

    static void openQuest(String quest) {
        Minecraft.getInstance().setScreen(new QuestStudioScreen(Minecraft.getInstance().screen, Tab.QUESTS, quest));
    }

    private QuestStudioScreen(@Nullable Screen parent, Tab tab, @Nullable String quest) {
        super(Component.literal("Quests"), VectorCanvas.create(400, 240), Placement.Screen.at(0, 0));
        this.parent = parent;
        this.tab = tab;
        this.quest = quest;
        dimBackground(true);
        QuestLibrary.init();
        canvas.add(Shapes.rect(0, 0, 4000, TOOLBAR).fill(0xF0181818));
        canvas.add(Shapes.rect(0, TOOLBAR, 4000, 4000).fill(0xFF232323));
        tabs = canvas.add(new TabBar<>(List.of(Tab.values()), t -> Component.literal(t.label), tab, t -> { this.tab = t; filter = ""; branchChosen = false; CAMERA.reset(); top(); }));
        tabs.at(4, 4);
        canvas.add(Button.of(20, "✕", this::onClose).size(20, 16)).id("close");
        canvas.add(Button.of(56, "refresh", QuestLibrary::refresh).size(56, 16)).id("refresh");
        canvas.add(body).at(0, TOOLBAR);
        canvas.add(status);
        QuestLibrary.refresh();
    }

    @Override
    protected void init() {
        super.init();
        QuestLibrary.listen(this::rebuild);
        canvas.size(width, height);
        placement = Placement.Screen.at(0, 0);
        canvas.find("close").at(width - 24, 4);
        canvas.find("refresh").at(width - 84, 4);
        status.at(8, height - 11);
        rebuild();
    }

    @Override
    public void removed() {
        QuestLibrary.listen(null);
        super.removed();
    }

    @Override
    public void onClose() {
        if (drafts.isEmpty()) back();
        else confirm("Reputations you changed are not saved.", "Close anyway", this::back);
    }

    private void back() {
        if (stale && parent instanceof GraphEditorScreen g) DialogNetwork.INSTANCE.sendToServer(new EditorPayloads.RequestOpen(g.dialogId(), g.npcId()));
        else Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        if (canvas.hasPopup()) { canvas.closePopups(); return false; }
        return super.shouldCloseOnEsc();
    }

    void say(boolean ok, Component text) { status.text((ok ? "§a" : "§c") + text.getString()); }

    // ---------------------------------------------------------------- frame

    private void rebuild() {
        float listY = list == null ? 0 : list.scrollY(), detailY = detail == null ? 0 : detail.scrollY();
        body.clear();
        float h = height - TOOLBAR - STATUS;
        if (tab == Tab.MAP) {
            detail = null;
            map(h);
            list.scrollTo(listY);
            return;
        }
        float left = tab == Tab.SETTINGS ? 0 : sideWidth();
        if (left > 0) {
            side(h, tab == Tab.REPUTATION || tab == Tab.QUESTS ? 22 : 0, w -> rows -> fillList(rows, w));
            if (tab == Tab.QUESTS) body.add(Button.of(left - 12, "+ new quest…", this::newQuest).size(left - 12, 16)).at(6, h - 18);
            if (tab == Tab.REPUTATION) {
                body.add(Button.of(left - 12, "+ new reputation…", () -> newReputation(null)).size(left - 12, 16)).at(6, h - 18);
            }
        }
        float w = Math.min(420, width - left - 12);
        Stack form = Stack.vertical().spacing(4).padding(4);
        QuestFields f = new QuestFields(form, w - 18, () -> canvas, this::rebuild);
        switch (tab) {
            case QUESTS -> quest(f);
            case REPUTATION -> reputation(f);
            case SETTINGS -> settings(f);
            case MAP -> {}
        }
        form.layout();
        detail = new ScrollPanel(w, h - 4, form);
        body.add(detail).at(left + 6, 2);
        if (list != null && left > 0) list.scrollTo(listY);
        detail.scrollTo(detailY);
    }

    private float sideWidth() { return Math.max(120, Math.min(200, width * 0.3f)); }

    /** The list on the left with its search; says where the rest begins. {@code fill} gets the width and then the rows. */
    private float side(float h, float under, java.util.function.Function<Float, Consumer<Stack>> fill) {
        float left = sideWidth();
        TextField find = new TextField(left - 12, filter, null);
        find.hint("find…");
        find.size(left - 12, 16);
        body.add(find).at(6, 6);
        Stack rows = Stack.vertical().spacing(2);
        Consumer<Stack> rest = fill.apply(left - 20);
        rest.accept(rows);
        list = new ScrollPanel(left - 12, h - 28 - under, rows);
        body.add(list).at(6, 26);
        ScrollPanel shown = list;
        find.onChange(s -> { filter = s; rest.accept(rows); shown.scrollTo(0); });
        body.add(Shapes.rect(left, 0, 1, h).fill(0xFF3A4048));
        return left;
    }

    private void fillList(Stack rows, float w) {
        rows.clear();
        String find = filter.toLowerCase(Locale.ROOT);
        if (tab == Tab.QUESTS) {
            var branches = branches().branches();
            branches.forEach((name, quests) -> {
                List<String> found = quests.stream().filter(id -> (id + " " + QuestLibrary.questTitle(id)).toLowerCase(Locale.ROOT).contains(find)).toList();
                if (found.isEmpty()) return;
                if (branches.size() > 1) heading(rows, w, (closed.contains(name) && find.isEmpty() ? "▸ " : "▾ ") + branchTitle(name), found.size(), () -> {
                    if (!closed.remove(name)) closed.add(name);
                    rebuild();
                });
                if (closed.contains(name) && find.isEmpty()) return;
                for (String id : found) {
                    row(rows, w, (problemsOf(id).isEmpty() ? "" : "§e⚠ §r") + QuestLibrary.questTitle(id), id.equals(quest), () -> { quest = id; top(); });
                }
            });
            if (QuestLibrary.quests().isEmpty()) rows.item(TextNode.of("§7(no saved quests yet)").scale(0.8f));
        } else {
            QuestLibrary.reputations().forEach((id, r) -> {
                String title = (drafts.containsKey(id) ? "§e● §r" : "") + (r.problems().isEmpty() ? "" : "§e⚠ §r") + r.definition().title().getString();
                if ((id + " " + title).toLowerCase(Locale.ROOT).contains(find)) row(rows, w, title, id.equals(reputation), () -> { reputation = id; top(); });
            });
            if (QuestLibrary.reputations().isEmpty()) rows.item(TextNode.of("§7(none yet)").scale(0.8f));
        }
        rows.layout();
    }

    /** Something else is shown now: from its beginning. */
    private void top() {
        if (detail != null) detail.scrollTo(0);
        rebuild();
    }

    /** Branches folded away in the list of quests. */
    private static final java.util.Set<String> closed = new java.util.HashSet<>();

    private void heading(Stack rows, float w, String label, int count, Runnable fold) {
        Button b = Button.of(w, "§b" + label, fold);
        b.align(TextNode.Align.LEFT);
        b.secondary(Component.literal(String.valueOf(count)));
        b.size(w, 14);
        rows.item(b);
    }

    private void row(Stack rows, float w, String label, boolean selected, Runnable pick) { row(rows, w, label, Component.empty(), selected, pick); }

    private void row(Stack rows, float w, String label, Component count, boolean selected, Runnable pick) {
        Button b = Button.of(w, (selected ? "▸ " : "") + label, pick);
        b.align(TextNode.Align.LEFT);
        b.secondary(count).tooltipWhenCut(true); // a second column, if only an empty one, has the label cut
        b.size(w, 16);
        rows.item(b);
    }

    private void confirm(String text, String yes, Runnable then) {
        float w = Math.min(280, width - 20), h = 70;
        CanvasGroup popup = new CanvasGroup();
        popup.at((width - w) / 2, (height - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of(text).at(8, 10).maxWidth((int) (w - 16)));
        popup.add(Button.of(100, yes, () -> { canvas.closePopups(); then.run(); }).size(100, 16)).at(w - 192, h - 24);
        popup.add(Button.of(80, "Cancel", canvas::closePopups).size(80, 16)).at(w - 88, h - 24);
        canvas.showPopup(null, popup);
    }

    // ---------------------------------------------------------------- quests

    // ---------------------------------------------------------------- the map

    private static final QuestMapView.Look MAP = new QuestMapView.Look(0xFF2B3038, 0xFF4A525E, 0xFF7DF9FF, 0xFFE8E8E8, 0xFF9AA4B0, 0xFFC9A24A, 0xFF6B5A34, 0xFFCC5544);
    private static final int[] GROUNDS = { 0xFF274566, 0xFF2F5530, 0xFF5E4A1E, 0xFF4C2F5E, 0xFF5E2C28, 0xFF1F5250 };

    /** The branch shown; null for all of them. */
    private @Nullable String branch;
    private boolean branchChosen;

    private static QuestBranches branches() {
        List<QuestBranches.Quest> all = new ArrayList<>();
        QuestLibrary.quests().forEach((id, q) -> all.add(new QuestBranches.Quest(id, QuestLibrary.string(q, "branch").orElse(""), QuestLibrary.strings(q, "after"), false)));
        return new QuestBranches(all);
    }

    private static String branchTitle(String branch) { return branch.isEmpty() ? "(nobody gives them)" : branch; }

    private void map(float h) {
        QuestBranches all = branches();
        if (!branchChosen || branch != null && !all.branches().containsKey(branch)) {
            branch = quest != null && QuestLibrary.quests().containsKey(quest) ? all.branchOf(quest)
                    : all.branches().size() > 1 && QuestLibrary.quests().size() > 12 ? all.branches().keySet().iterator().next() : null;
            branchChosen = !QuestLibrary.quests().isEmpty();
        }
        float left = side(h, 0, w -> rows -> branchList(all, rows, w));
        QuestBranches.View view = all.view(branch, true);
        List<QuestMapView.Card> cards = new ArrayList<>();
        List<QuestMapView.Link> links = new ArrayList<>();
        QuestLibrary.quests().forEach((id, q) -> {
            if (!view.contains(id)) return;
            QuestMapView.Card card = card(id, q);
            cards.add(view.own().contains(id) ? card : card.elsewhere(Component.literal("→ " + branchTitle(all.branchOf(id))), 0xFF363C46));
            for (String a : QuestLibrary.strings(q, "after")) {
                if (view.contains(a) && (view.own().contains(a) || view.own().contains(id))) links.add(new QuestMapView.Link(a, id, false, false));
            }
            for (String other : QuestLibrary.strings(q, "closes")) if (id.compareTo(other) < 0 && view.contains(other)) links.add(new QuestMapView.Link(id, other, false, true));
        });
        QuestMapView map = body.add(new QuestMapView(width - left - 1, h - 42, cards, links, quest, MAP, CAMERA, new QuestMapView.Listener() {
            @Override public void pick(String id) { if (view.own().contains(id)) show(id); else over(all, id); }
            @Override public boolean links() { return true; }
            @Override public void link(String from, String to) { comesAfter(to, from, true); }
            @Override public void menu(String id, float x, float y) { cardMenu(id).open(canvas, x, y); }
        }));
        map.at(left + 1, 26);
        body.add(Button.of(100, "+ new link…", () -> SuggestionPicker.open(canvas, "Which quest opens later?", List.of("@quests"),
                to -> SuggestionPicker.open(canvas, "After which one?", List.of("@quests"), from -> comesAfter(to, from, true)))).size(100, 16)).at(left + 6, 6);
        body.add(Button.of(60, "show all", map::showAll).size(60, 16)).at(left + 110, 6);
        if (cards.isEmpty()) body.add(TextNode.of("§7(no saved quests yet)")).at(left + 8, 32);
        TextNode note = TextNode.of("§7Drag from one quest to another, and the other opens after it. Right-click a quest for more. Red dashes: cannot go together.").scale(0.8f);
        body.add(note.maxWidth((int) (width - left - 16)).ellipsis(true)).at(left + 8, h - 12);
    }

    /** To another branch, with this quest in the middle. */
    private void over(QuestBranches all, String id) {
        quest = id;
        branch = all.branchOf(id);
        CAMERA.reset();
        rebuild();
    }

    private void branchList(QuestBranches all, Stack rows, float w) {
        rows.clear();
        String wanted = filter.toLowerCase(Locale.ROOT).trim();
        if (wanted.isEmpty()) {
            row(rows, w, "Everything", branch == null, () -> { branch = null; CAMERA.reset(); rebuild(); });
            all.branches().forEach((name, quests) -> row(rows, w, branchTitle(name), Component.literal(String.valueOf(quests.size())), name.equals(branch), () -> {
                branch = name;
                quest = null;
                CAMERA.reset();
                rebuild();
            }));
        } else for (String id : QuestLibrary.quests().keySet()) {
            String title = QuestLibrary.questTitle(id);
            if ((id + " " + title).toLowerCase(Locale.ROOT).contains(wanted)) row(rows, w, title, id.equals(quest), () -> over(all, id));
        }
        rows.layout();
    }

    private static QuestMapView.Card card(String id, JsonObject q) {
        String category = QuestLibrary.string(q, "category").orElse("");
        int steps = QuestLibrary.objects(q, "steps").size(), ends = QuestLibrary.objects(q, "ends").size();
        List<String> problems = problemsOf(id);
        List<Component> tip = new ArrayList<>(List.of(Component.literal(id), Component.literal("§7" + QuestLibrary.string(q, "start").orElse("(nothing starts it)"))));
        problems.forEach(p -> tip.add(Component.literal("§e" + p)));
        ItemStack icon = QuestLibrary.string(q, "reward").map(ResourceLocation::tryParse).flatMap(BuiltInRegistries.ITEM::getOptional).map(ItemStack::new).orElse(ItemStack.EMPTY);
        boolean secret = QuestLibrary.string(q, "ahead").filter("secret"::equals).isPresent();
        return new QuestMapView.Card(id, Component.literal(category + (secret ? "  ·  secret" : "")), GROUNDS[Math.floorMod(category.hashCode(), GROUNDS.length)],
                Component.literal(QuestLibrary.questTitle(id)), Component.literal(steps + (steps == 1 ? " step · " : " steps · ") + ends + (ends == 1 ? " ending" : " endings")),
                problems.isEmpty() ? 0xFF55606E : 0xFFE0B040, problems.isEmpty() ? null : TextNode.of("§e⚠"), icon, false, tip);
    }

    private void show(String id) {
        quest = id;
        filter = "";
        tab = Tab.QUESTS;
        tabs.selected(Tab.QUESTS);
        top();
    }

    private ContextMenu cardMenu(String id) {
        JsonObject q = QuestLibrary.quests().get(id);
        ContextMenu menu = ContextMenu.create().header(Component.literal(QuestLibrary.questTitle(id)), 0xFF7DF9FF).item("Show the whole quest", () -> show(id));
        List<JsonObject> steps = QuestLibrary.objects(q, "steps");
        if (!steps.isEmpty()) menu.item("Go to its first node", () -> go(QuestLibrary.Place.of(steps.get(0))));
        menu.separator().item("Comes after…", () -> SuggestionPicker.open(canvas, "Comes after", List.of("@quests"), s -> comesAfter(id, s, true)));
        for (String a : QuestLibrary.strings(q, "after")) menu.item("No longer after " + QuestLibrary.questTitle(a), () -> comesAfter(id, a, false));
        return menu;
    }

    /** Asks the server to write it into the dialog of the later quest. */
    private void comesAfter(String quest, String other, boolean on) {
        JsonObject q = QuestLibrary.quests().get(quest);
        List<String> after = new ArrayList<>(QuestLibrary.strings(q, "after"));
        if (on == after.contains(other)) return;
        if (on) after.add(other); else after.remove(other);
        if (parent instanceof GraphEditorScreen g && QuestLibrary.string(q, "start").filter(g.dialogId().toString()::equals).isPresent()) {
            if (g.unsaved()) { say(false, Component.literal("Save " + g.dialogId() + " first: this quest begins in it")); return; }
            stale = true;
        }
        QuestLibrary.ask("quest_after", quest, Forms.toJson(com.mojang.serialization.Codec.STRING.listOf(), after));
    }

    private static List<String> problemsOf(String quest) {
        return QuestLibrary.problems().stream().filter(p -> p.contains("'" + quest + "'")).toList();
    }

    private void quest(QuestFields f) {
        JsonObject q = quest == null ? null : QuestLibrary.quests().get(quest);
        if (q == null) {
            if (quest != null) f.warn("'" + quest + "' is not on the server yet: save the dialog first.");
            else f.note("Pick a quest, or make a new one with the button below the list. In a dialog's own graph: right-click ▸ Quest ▸ Insert a ready quest…");
            if (!QuestLibrary.problems().isEmpty()) f.heading("Problems");
            QuestLibrary.problems().forEach(f::warn);
            return;
        }
        String id = quest;
        f.stack().item(TextNode.of(QuestLibrary.questTitle(id)).color(0xFF7DF9FF).shadow(true).maxWidth((int) f.inner()));
        String state = q.get("state").getAsString();
        f.note(id + "  ·  for you: " + state + (state.equals("active") ? ", step " + q.get("step").getAsInt() : ""));
        problemsOf(id).forEach(f::warn);

        links(f, "after", QuestLibrary.strings(q, "after"));
        links(f, "cannot go together with", QuestLibrary.strings(q, "closes"));
        links(f, "leads to", QuestLibrary.quests().entrySet().stream().filter(e -> QuestLibrary.strings(e.getValue(), "after").contains(id)).map(Map.Entry::getKey).toList());

        f.heading("Steps");
        for (JsonObject s : QuestLibrary.objects(q, "steps")) {
            int n = s.get("step").getAsInt(), goals = s.get("objectives").getAsInt();
            String text = s.get("text").getAsString();
            place(f, n + ".  " + (text.isBlank() ? "(no text)" : text), s, "try", () -> test(id, "step:" + n));
            f.note(s.get("dialog").getAsString() + "  ·  " + (goals == 0 ? "goes on by talking" : goals + (goals == 1 ? " objective" : " objectives"))
                    + (s.get("advances").getAsBoolean() ? ", goes on by itself" : ""));
        }
        f.heading("Endings");
        List<JsonObject> ends = QuestLibrary.objects(q, "ends");
        if (ends.isEmpty()) f.note("(none)");
        for (JsonObject e : ends) {
            String outcome = e.get("outcome").getAsString();
            place(f, "✔  " + outcome, e, "try", () -> test(id, "complete:" + outcome));
            StringBuilder line = new StringBuilder(e.get("dialog").getAsString() + "  ·  from step " + e.get("from").getAsInt());
            QuestLibrary.withTies(e.getAsJsonObject("reputation")).forEach((id2, n) -> line.append(n < 0 ? "  §c▼ " : "  §a▲ ")
                    .append(QuestLibrary.reputationTitle(id2)).append(' ').append(QuestFields.signed(n)));
            f.note(line.toString());
        }
        List<JsonObject> fails = QuestLibrary.objects(q, "fails");
        if (!fails.isEmpty()) f.heading("Failed at");
        for (JsonObject x : fails) place(f, "✖  " + x.get("node").getAsString(), x, null, null);

        f.heading("Try it on yourself");
        f.buttons("Take", (Runnable) () -> test(id, "take"), "Fail", (Runnable) () -> test(id, "fail"), "Forget", (Runnable) () -> test(id, "forget"));
        f.note("The saved quest is tried, not what is still open unsaved. Rewards are given by the dialog, so none come from here.");
    }

    private static void test(String quest, String what) { QuestLibrary.ask("quest_test", quest, what); }

    private void links(QuestFields f, String label, List<String> quests) {
        if (quests.isEmpty()) return;
        f.label(label);
        for (String id : quests) {
            f.button((QuestLibrary.quests().containsKey(id) ? "" : "§c") + QuestLibrary.questTitle(id), () -> { quest = id; top(); }).align(TextNode.Align.LEFT);
        }
    }

    /** A row that leads to its node, with a button beside it. */
    private void place(QuestFields f, String label, JsonObject at, @Nullable String button, @Nullable Runnable action) {
        float w = button == null ? f.inner() : f.inner() - 34;
        Stack row = Stack.horizontal().spacing(2);
        Button go = Button.of(w, label, () -> go(QuestLibrary.Place.of(at)));
        go.align(TextNode.Align.LEFT);
        go.secondary(Component.empty()).tooltipWhenCut(true);
        go.size(w, 16);
        row.item(go);
        if (button != null) row.item(Button.of(32, button, action).size(32, 16));
        f.stack().item(row);
    }

    private void go(QuestLibrary.Place place) {
        go(place.dialog(), g -> g.goTo(place.path(), place.node()), () -> QuestLibrary.focusNext(place));
    }

    private void newQuest() {
        QuestTemplatePopup.create(canvas, (id, dialog) -> go(dialog, g -> g.insertQuest(id), () -> QuestLibrary.insertNext(dialog, id)));
    }

    /** To a dialog's graph: the one that is open beneath, or another from the server. */
    private void go(ResourceLocation dialog, Consumer<GraphEditorScreen> here, Runnable before) {
        if (!drafts.isEmpty()) { confirm("Reputations you changed are not saved.", "Go anyway", () -> { drafts.clear(); go(dialog, here, before); }); return; }
        if (parent instanceof GraphEditorScreen g && g.dialogId().equals(dialog) && !stale) {
            Minecraft.getInstance().setScreen(g);
            here.accept(g);
            return;
        }
        Runnable open = () -> {
            before.run();
            DialogNetwork.INSTANCE.sendToServer(new EditorPayloads.RequestOpen(dialog,
                    // The NPC goes with its own dialog only: saving another one must not make it speak that.
                    parent instanceof GraphEditorScreen g && g.dialogId().equals(dialog) ? g.npcId() : -1));
        };
        if (parent instanceof GraphEditorScreen g && g.unsaved()) confirm("This leads to another dialog. Unsaved changes in " + g.dialogId() + " will be lost.", "Go anyway", () -> { g.letGo(); open.run(); });
        else open.run();
    }

    // ---------------------------------------------------------------- reputation

    private void newReputation(@Nullable Reputation from) {
        QuestTemplatePopup.askId(canvas, from == null ? "New reputation" : "Copy as", from == null ? "" : ResourceLocation.parse(reputation).getPath(), "Create", name -> {
            String id = DialogManager.WORLD_NAMESPACE + ":" + name;
            if (QuestLibrary.reputations().containsKey(id)) { say(false, Component.literal(id + " is there already")); return; }
            reputation = id;
            Reputation made = from != null ? from : Reputation.titled(Component.literal(Character.toUpperCase(name.charAt(0)) + name.substring(1).replace('_', ' ')));
            QuestLibrary.ask("reputation_save", id, Forms.toJson(Reputation.CODEC, made));
        });
    }

    private void reputation(QuestFields f) {
        QuestLibrary.Rep saved = reputation == null ? null : QuestLibrary.reputations().get(reputation);
        if (saved == null) {
            f.note("How an NPC, or a whole group of them, regards each player: a number read as named levels. Quests raise and lower it, "
                    + "conditions ask for it, and a tie passes a share of every change on: to friends, or to rivals who take it the other way.");
            f.note("An NPC gets one in its own panel; NPCs that share one form a group. An NPC without any has no regard to win or lose.");
            return;
        }
        String id = reputation;
        Reputation[] now = { drafts.getOrDefault(id, saved.definition()) };
        Consumer<UnaryOperator<Reputation>> edit = change -> {
            now[0] = change.apply(now[0]);
            drafts.put(id, now[0]);
        };
        f.stack().item(TextNode.of(now[0].title().getString()).color(0xFF7DF9FF).shadow(true).maxWidth((int) f.inner()));
        f.note(id);
        saved.problems().forEach(f::warn);
        if (!saved.writable()) {
            f.note("This one comes with a data pack, so it is read-only here.");
            f.button("Copy it to the world…", () -> newReputation(now[0]));
        } else {
            f.buttons("Save", (Runnable) () -> {
                Reputation r = drafts.remove(id);
                QuestLibrary.ask("reputation_save", id, Forms.toJson(Reputation.CODEC, r == null ? now[0] : r));
            }, "Revert", (Runnable) () -> { drafts.remove(id); rebuild(); }, "Delete…", (Runnable) () ->
                    confirm("Delete " + id + "? Players' points stay in the save.", "Delete", () -> { drafts.remove(id); QuestLibrary.ask("reputation_delete", id, ""); }));
        }

        f.heading("As players read it");
        f.component("title", now[0].title(), c -> edit.accept(r -> r.withTitle(c)));
        f.component("description", now[0].description(), c -> edit.accept(r -> r.withDescription(c)));
        f.item("icon", now[0].icon().toString(), s -> Optional.ofNullable(ResourceLocation.tryParse(s)).ifPresent(i -> edit.accept(r -> r.withIcon(i))));
        f.choice("in the journal", List.of(Reputation.Show.values()), now[0].show(), s -> switch (s) {
            case KNOWN -> "once the player has met them";
            case ALWAYS -> "always";
            case NEVER -> "never";
        }, s -> edit.accept(r -> r.withShow(s)));
        f.toggle("with the points, not only the level", now[0].numbers(), v -> edit.accept(r -> r.withNumbers(v)));

        f.heading("Points");
        f.label("the least  ·  the most  ·  what a new player begins with");
        Stack range = Stack.horizontal().spacing(2);
        float third = (f.inner() - 4) / 3;
        cell(range, third, String.valueOf(now[0].min()), s -> edit.accept(r -> r.withRange(Parse.intOr(s, r.min()), r.max(), r.start()))).filter(POINTS);
        cell(range, third, String.valueOf(now[0].max()), s -> edit.accept(r -> r.withRange(r.min(), Parse.intOr(s, r.max()), r.start()))).filter(POINTS);
        cell(range, third, String.valueOf(now[0].start()), s -> edit.accept(r -> r.withRange(r.min(), r.max(), Parse.intOr(s, r.start())))).filter(POINTS);
        f.stack().item(range);

        levels(f, now[0], v -> edit.accept(r -> r.withLevels(v)));
        ties(f, id, now[0], v -> edit.accept(r -> r.withTies(v)));

        f.heading("Who has it");
        List<String> npcs = QuestLibrary.npcs().entrySet().stream().filter(e -> e.getValue().reputation().filter(id::equals).isPresent())
                .map(e -> QuestLibrary.npcLabel(e.getKey())).toList();
        f.note(npcs.isEmpty() ? "No NPC the server has seen. Choose it in an NPC's panel." : String.join("\n", npcs));
    }

    private static final java.util.function.Predicate<String> POINTS = s -> s.matches("-?\\d{0,7}");

    private TextField cell(Stack row, float w, String value, Consumer<String> set) {
        TextField t = new TextField(w, value, set);
        t.size(w, 16);
        row.item(t);
        return t;
    }

    private void levels(QuestFields f, Reputation r, Consumer<List<Reputation.Level>> set) {
        f.heading("Levels");
        f.label("id  ·  from so many points  ·  name  ·  color");
        List<Reputation.Level> now = new ArrayList<>(r.levels());
        Runnable put = () -> set.accept(new ArrayList<>(now));
        float id = 62, at = 44, color = 52, title = f.inner() - id - at - color - 16 - 8;
        for (int i = 0; i < now.size(); i++) {
            int k = i;
            Reputation.Level l = now.get(i);
            Stack row = Stack.horizontal().spacing(2);
            cell(row, id, l.id(), s -> { now.set(k, new Reputation.Level(s.trim(), now.get(k).at(), now.get(k).title(), now.get(k).color())); put.run(); })
                    .filter(s -> s.matches("[a-z0-9_]*"));
            cell(row, at, String.valueOf(l.at()), s -> { now.set(k, new Reputation.Level(now.get(k).id(), Parse.intOr(s, now.get(k).at()), now.get(k).title(), now.get(k).color())); put.run(); })
                    .filter(POINTS);
            cell(row, title, MarkdownText.serialize(l.title()).orElse(l.title().getString()),
                    s -> { now.set(k, new Reputation.Level(now.get(k).id(), now.get(k).at(), MarkdownText.parse(s), now.get(k).color())); put.run(); });
            cell(row, color, String.format(Locale.ROOT, "#%06x", l.color()), s -> {
                if (!s.matches("#?[0-9a-fA-F]{6}")) return;
                now.set(k, new Reputation.Level(now.get(k).id(), now.get(k).at(), now.get(k).title(), Integer.parseInt(s.replace("#", ""), 16)));
                put.run();
            }).filter(s -> s.matches("#?[0-9a-fA-F]{0,6}"));
            row.item(Button.of(16, "✕", () -> { now.remove(k); put.run(); rebuild(); }).size(16, 16));
            f.stack().item(row);
        }
        f.buttons("+ level", (Runnable) () -> {
            int top = now.isEmpty() ? 0 : now.get(now.size() - 1).at() + 100;
            int n = now.size() + 1;
            while (r.level("level_" + n).isPresent()) n++;
            now.add(new Reputation.Level("level_" + n, top, Component.literal("Level " + n), 0xE0C080));
            put.run();
            rebuild();
        }, "The usual six", (Runnable) () -> { set.accept(Reputation.DEFAULT_LEVELS); rebuild(); });
    }

    private void ties(QuestFields f, String self, Reputation r, Consumer<List<Reputation.Tie>> set) {
        f.heading("Friends and rivals");
        f.note("What share of a change is felt elsewhere, in percent. A friend (above 0) shares the good and the bad; a rival (below 0) is offended by what is gained here.");
        List<Reputation.Tie> now = new ArrayList<>(r.ties());
        Runnable put = () -> set.accept(new ArrayList<>(now));
        for (int i = 0; i < now.size(); i++) {
            int k = i;
            Reputation.Tie t = now.get(i);
            Stack row = Stack.horizontal().spacing(2);
            float w = f.inner() - 48 - 16 - 4;
            Button who = Button.of(w, (t.share() < 0 ? "§crival §r" : "§afriend §r") + QuestLibrary.reputationTitle(t.reputation().toString()), null);
            who.align(TextNode.Align.LEFT);
            who.size(w, 16);
            row.item(who);
            cell(row, 48, String.valueOf(Math.round(t.share() * 100)), s -> {
                float share = Math.max(-10, Math.min(10, Parse.intOr(s, Math.round(now.get(k).share() * 100)) / 100f));
                now.set(k, new Reputation.Tie(t.reputation(), share));
                put.run();
            }).filter(s -> s.matches("-?\\d{0,4}"));
            row.item(Button.of(16, "✕", () -> { now.remove(k); put.run(); rebuild(); }).size(16, 16));
            f.stack().item(row);
        }
        Consumer<Float> add = share -> SuggestionPicker.open(canvas, share < 0 ? "Rival" : "Friend", List.of("@reputations"), s -> {
            if (s.equals(self)) return;
            now.removeIf(t -> t.reputation().toString().equals(s));
            now.add(new Reputation.Tie(ResourceLocation.parse(s), share));
            put.run();
            rebuild();
        });
        f.buttons("+ friend…", (Runnable) () -> add.accept(0.5f), "+ rival…", (Runnable) () -> add.accept(-0.5f));
        f.note("A tie goes one way. For enemies on both sides, add one in the other reputation too.");
    }

    // ---------------------------------------------------------------- settings

    private void settings(QuestFields f) {
        QuestSettings s = settings = QuestLibrary.settings();
        f.note("For the whole server, whatever single quests say. Kept in config/npcs_ld/quests.json; applies at once.");
        f.heading("Everything");
        f.toggle("quests: they can be taken and move on", s.quests(), v -> put(x -> new QuestSettings(v, x.reputation(), x.rules(), x.shown(), x.npcVisibility(), x.shareKills())));
        f.toggle("reputation", s.reputation(), v -> put(x -> new QuestSettings(x.quests(), v, x.rules(), x.shown(), x.npcVisibility(), x.shareKills())));
        f.toggle("NPCs may be there for some players only", s.npcVisibility(), v -> put(x -> new QuestSettings(x.quests(), x.reputation(), x.rules(), x.shown(), v, x.shareKills())));
        f.numberWhenDone("a kill counts for players so near the killer too, in blocks (0 = each for themselves)", s.shareKills(), 0, 256,
                v -> put(x -> new QuestSettings(x.quests(), x.reputation(), x.rules(), x.shown(), x.npcVisibility(), v)));

        f.heading("Rules");
        var r = s.rules();
        f.toggle("friends and rivals hear of a change", r.ties(), v -> rules(x -> new QuestSettings.Rules(v, x.timeLimits(), x.failOnDeath(), x.closes(), x.repeats())));
        f.toggle("time limits", r.timeLimits(), v -> rules(x -> new QuestSettings.Rules(x.ties(), v, x.failOnDeath(), x.closes(), x.repeats())));
        f.toggle("a death can fail a quest", r.failOnDeath(), v -> rules(x -> new QuestSettings.Rules(x.ties(), x.timeLimits(), v, x.closes(), x.repeats())));
        f.toggle("quests close one another", r.closes(), v -> rules(x -> new QuestSettings.Rules(x.ties(), x.timeLimits(), x.failOnDeath(), v, x.repeats())));
        f.toggle("quests may be repeated", r.repeats(), v -> rules(x -> new QuestSettings.Rules(x.ties(), x.timeLimits(), x.failOnDeath(), x.closes(), v)));

        f.heading("What players see");
        var w = s.shown();
        f.toggle("quests in the journal, on the screen and over NPCs", w.journal(), v -> shown(x -> new QuestSettings.Shown(v, x.available(), x.failed(), x.recipients(), x.consequences(), x.optionHints(), x.notices(), x.distances(), x.map())));
        f.toggle("also those not taken yet, with a \"!\"", w.available(), v -> shown(x -> new QuestSettings.Shown(x.journal(), v, x.failed(), x.recipients(), x.consequences(), x.optionHints(), x.notices(), x.distances(), x.map())));
        f.toggle("failed ones stay in the journal", w.failed(), v -> shown(x -> new QuestSettings.Shown(x.journal(), x.available(), v, x.recipients(), x.consequences(), x.optionHints(), x.notices(), x.distances(), x.map())));
        f.toggle("whom a quest can be handed to", w.recipients(), v -> shown(x -> new QuestSettings.Shown(x.journal(), x.available(), x.failed(), v, x.consequences(), x.optionHints(), x.notices(), x.distances(), x.map())));
        List<Optional<QuestStartNode.Consequences>> ways = new ArrayList<>(List.of(Optional.empty()));
        for (var c : QuestStartNode.Consequences.values()) ways.add(Optional.of(c));
        f.choice("who will be glad or offended", ways, w.consequences(), c -> c.map(x -> switch (x) {
            case NONE -> "never shown";
            case DIRECTION -> "always as ▲ and ▼";
            case NUMBERS -> "always with the points";
        }).orElse("as each quest says"), c -> shown(x -> new QuestSettings.Shown(x.journal(), x.available(), x.failed(), x.recipients(), c, x.optionHints(), x.notices(), x.distances(), x.map())));
        f.toggle("the same beside the answers in a conversation", w.optionHints(), v -> shown(x -> new QuestSettings.Shown(x.journal(), x.available(), x.failed(), x.recipients(), x.consequences(), v, x.notices(), x.distances(), x.map())));
        f.toggle("notices: reputation, completed, failed", w.notices(), v -> shown(x -> new QuestSettings.Shown(x.journal(), x.available(), x.failed(), x.recipients(), x.consequences(), x.optionHints(), v, x.distances(), x.map())));
        f.toggle("where NPCs stand", w.distances(), v -> shown(x -> new QuestSettings.Shown(x.journal(), x.available(), x.failed(), x.recipients(), x.consequences(), x.optionHints(), x.notices(), v, x.map())));
        f.choice("the journal's map of quests that come after one another", List.of(QuestSettings.Ahead.values()), w.map(), a -> switch (a) {
            case OFF -> "no map";
            case KNOWN -> "only quests the player knows";
            case NEXT -> "and the next ones as ???";
            case ALL -> "every quest by its name";
        }, a -> shown(x -> new QuestSettings.Shown(x.journal(), x.available(), x.failed(), x.recipients(), x.consequences(), x.optionHints(), x.notices(), x.distances(), a)));
    }

    private void rules(UnaryOperator<QuestSettings.Rules> change) {
        put(x -> new QuestSettings(x.quests(), x.reputation(), change.apply(x.rules()), x.shown(), x.npcVisibility(), x.shareKills()));
    }

    private void shown(UnaryOperator<QuestSettings.Shown> change) {
        put(x -> new QuestSettings(x.quests(), x.reputation(), x.rules(), change.apply(x.shown()), x.npcVisibility(), x.shareKills()));
    }

    private void put(UnaryOperator<QuestSettings> change) {
        settings = change.apply(settings == null ? QuestLibrary.settings() : settings);
        QuestLibrary.ask("settings_save", "", Forms.toJson(QuestSettings.CODEC, settings));
    }
}
