package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.EntryEdge;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.QuestNode;
import net.ledok.npcsld.dialog.node.QuestStartNode;
import net.ledok.npcsld.quest.QuestTemplates;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;
import net.ledok.vectorlib.client.canvas.widget.Stack;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;

/** Popups that put a ready quest into the open dialog, or keep a piece of it for later. */
final class QuestTemplatePopup {
    private QuestTemplatePopup() {}

    private static CanvasGroup frame(VectorCanvas canvas, String title, float w, float h) {
        CanvasGroup popup = new CanvasGroup();
        popup.at((canvas.width() - w) / 2, (canvas.height() - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of(title).at(8, 8).color(0xFF7DF9FF).shadow(true));
        popup.add(Button.of(16, "✕", canvas::closeTopPopup).size(16, 16)).at(w - 22, 6);
        return popup;
    }

    /** What an author types, as a quest id. */
    static String cleanId(String s) { return latin(s.trim().toLowerCase(Locale.ROOT)).replaceAll("[^a-z0-9_.-]+", "_"); }

    private static final String CYRILLIC = "абвгґдеєжзиіїйклмнопрстуфхцчшщьюяёыэъ";
    private static final String[] LATIN = ("a b v h g d e ie zh z y i i i k l m n o p r s t u f kh ts ch sh shch - iu ia e y e -").split(" ");

    /** Titles are written in the author's own language, ids are not: letters turned to what they sound like, accents dropped. */
    private static String latin(String s) {
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) {
            int at = CYRILLIC.indexOf(c);
            if (at < 0) out.append(c);
            else if (!LATIN[at].equals("-")) out.append(LATIN[at]);
        }
        return java.text.Normalizer.normalize(out, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
    }

    /** The name itself, or with a number behind it while a quest here is called so already. */
    private static String freeId(String id) {
        java.util.Set<String> taken = new java.util.HashSet<>(QuestLibrary.quests().keySet());
        GraphEditorScreen.openQuestNodes().stream().filter(QuestStartNode.class::isInstance).forEach(n -> taken.add(n.quest()));
        String free = id;
        for (int i = 2; taken.contains(free); i++) free = id + "_" + i;
        return free;
    }

    static void askId(VectorCanvas canvas, String title, String value, String button, Consumer<String> done) { askId(canvas, title, "", value, button, done); }

    /** @param note what the author should know before doing it */
    static void askId(VectorCanvas canvas, String title, String note, String value, String button, Consumer<String> done) {
        float w = Math.min(260, canvas.width() - 40), h = note.isEmpty() ? 74 : 118;
        CanvasGroup popup = frame(canvas, title, w, h);
        if (!note.isEmpty()) popup.add(TextNode.of(note).at(8, 46).color(0xFFFFC080).scale(0.75f).maxWidth((int) (w - 16)));
        TextField field = new TextField(w - 16, value, null);
        field.size(w - 16, 16);
        popup.add(field).at(8, 26);
        Runnable ok = () -> {
            String id = cleanId(field.text());
            if (!QuestNode.validId(id)) { field.text(id); return; }
            canvas.closeTopPopup();
            done.accept(id);
        };
        field.onSubmit(ok);
        popup.add(Button.of(80, button, ok).size(80, 16)).at(w - 88, h - 24);
        canvas.pushPopup(null, popup);
        canvas.focus(field);
    }

    /** A new quest: its name, and the dialog that is to hold it, one's own unless another is chosen. */
    static void create(VectorCanvas canvas, java.util.function.BiConsumer<String, ResourceLocation> done) {
        float w = Math.min(300, canvas.width() - 40), h = 122;
        CanvasGroup popup = frame(canvas, "New quest", w, h);
        popup.add(TextNode.of("call the quest").at(8, 24).color(0xFFB0B0B0).scale(0.8f));
        TextField name = new TextField(w - 16, "", null);
        name.size(w - 16, 16);
        popup.add(name).at(8, 33);
        popup.add(TextNode.of("in the dialog (one that isn't there yet is made)").at(8, 55).color(0xFFB0B0B0).scale(0.8f));
        TextField dialog = new TextField(w - 38, "", null);
        dialog.size(w - 38, 16);
        popup.add(dialog).at(8, 64);
        String[] proposed = { "" };
        name.onChange(s -> {
            if (!dialog.text().equals(proposed[0])) return; // chosen by hand
            proposed[0] = s.isBlank() ? "" : DialogManager.WORLD_NAMESPACE + ":" + cleanId(s);
            dialog.text(proposed[0]);
        });
        popup.add(Button.of(18, "▾", () -> SuggestionPicker.open(canvas, "Which dialog?", List.of("@dialogs"), dialog::text)).size(18, 16)).at(w - 26, 64);
        TextNode wrong = popup.add(TextNode.of("").at(8, h - 20).color(0xFFFF8080).scale(0.8f).maxWidth((int) (w - 104)));
        Runnable ok = () -> {
            String quest = cleanId(name.text());
            ResourceLocation at = ResourceLocation.tryParse(dialog.text().trim());
            if (!QuestNode.validId(quest)) wrong.text("This name can't be used.");
            else if (QuestLibrary.quests().containsKey(quest)) wrong.text("There is such a quest already.");
            else if (at == null || at.getPath().isEmpty()) wrong.text("Not a dialog's id.");
            else {
                canvas.closeTopPopup();
                done.accept(quest, at);
            }
        };
        name.onSubmit(ok);
        dialog.onSubmit(ok);
        popup.add(Button.of(80, "Go on", ok).size(80, 16)).at(w - 88, h - 24);
        canvas.pushPopup(null, popup);
        canvas.focus(name);
    }

    static void insertBelow(VectorCanvas canvas, GraphView view, String quest) {
        float y = 0;
        for (GraphNode n : view.model().graph().nodes().values()) y = Math.max(y, n.pos().y() + 160);
        insert(canvas, view, 60, y, quest);
    }

    static void insert(VectorCanvas canvas, GraphView view, float x, float y) {
        insert(canvas, view, x, y, cleanId(view.model().id().getPath().replace('/', '_')));
    }

    private static void insert(VectorCanvas canvas, GraphView view, float x, float y, String base) {
        float w = Math.min(340, canvas.width() - 40), h = Math.min(290, canvas.height() - 30);
        CanvasGroup popup = frame(canvas, "Insert a ready quest", w, h);
        TextField id = new TextField(w - 90, base, null);
        id.size(w - 90, 16);
        popup.add(TextNode.of("call the quest").at(8, 30).color(0xFFB0B0B0).scale(0.8f));
        popup.add(id).at(82, 26);
        Stack stack = Stack.vertical().spacing(4).padding(2);
        ScrollPanel scroll = new ScrollPanel(w - 16, h - 68, stack);
        popup.add(scroll).at(8, 48);
        TextNode wrong = popup.add(TextNode.of("").at(8, h - 14).color(FormFields.WRONG).scale(0.8f).maxWidth((int) (w - 16)));
        Runnable fill = () -> {
            stack.clear();
            float inner = w - 26;
            if (QuestLibrary.templates().isEmpty()) stack.item(TextNode.of("§7fetching…").scale(0.8f));
            QuestLibrary.templates().forEach((name, t) -> {
                boolean own = name.startsWith(DialogManager.CONFIG_NAMESPACE + ":");
                Stack row = Stack.horizontal().spacing(2);
                Button put = Button.of(own ? inner - 18 : inner, t.title().getString(), () -> {
                    String quest = cleanId(id.text());
                    if (!QuestNode.validId(quest)) { wrong.text("This name can't be used."); return; }
                    // Two beginnings under one name are one broken quest; an ending for a further recipient takes the name of its quest.
                    if (!freeId(quest).equals(quest) && QuestLibrary.nodes(t.graph()).stream().anyMatch(QuestStartNode.class::isInstance)) {
                        wrong.text("There is a quest called " + quest + " already. How about this name?");
                        id.text(freeId(quest));
                        return;
                    }
                    canvas.closePopups();
                    var placed = view.model().insert(QuestTemplates.withQuest(t.graph(), t.quest(), quest), x, y);
                    view.selectIds(placed);
                    // Its beginning in the middle, or for a second recipient the ending.
                    var g = view.model().graph();
                    placed.stream().min(java.util.Comparator.comparingInt(n -> g.node(n) instanceof QuestStartNode ? 0 : g.node(n) instanceof QuestNode ? 1 : 2)).ifPresent(view::focusNode);
                });
                put.align(TextNode.Align.LEFT);
                put.size(own ? inner - 18 : inner, 16);
                row.item(put);
                if (own) {
                    Button drop = Button.of(16, "✕", () -> QuestLibrary.ask("template_delete", name, ""));
                    drop.size(16, 16);
                    row.item(drop);
                }
                stack.item(row);
                if (!t.description().getString().isBlank()) {
                    stack.item(TextNode.of(t.description().getString()).color(0xFF909090).scale(0.75f).maxWidth((int) inner));
                }
            });
            stack.layout();
        };
        fill.run();
        QuestLibrary.listen(fill);
        QuestLibrary.ask("templates");
        canvas.showPopup(null, popup);
    }

    /** The selected nodes with what connects them, under a name of the author's. */
    static void save(VectorCanvas canvas, GraphView view) {
        DialogGraph g = view.model().graph();
        List<GraphNode> nodes = view.selection().stream().map(g::node).filter(java.util.Objects::nonNull).toList();
        if (nodes.isEmpty()) return;
        float w = Math.min(300, canvas.width() - 40), h = 116;
        CanvasGroup popup = frame(canvas, "Save " + nodes.size() + " nodes as a template", w, h);
        popup.add(TextNode.of("title").at(8, 24).color(0xFFB0B0B0).scale(0.8f));
        TextField title = new TextField(w - 16, "", null);
        title.size(w - 16, 16);
        popup.add(title).at(8, 33);
        popup.add(TextNode.of("what it is for").at(8, 54).color(0xFFB0B0B0).scale(0.8f));
        TextField about = new TextField(w - 16, "", null);
        about.size(w - 16, 16);
        popup.add(about).at(8, 63);
        TextNode wrong = popup.add(TextNode.of("").at(8, h - 24).color(FormFields.WRONG).scale(0.8f).maxWidth((int) (w - 104)));
        QuestLibrary.ask("templates"); // to know which names are taken
        String[] asked = { "" };
        Runnable ok = () -> {
            String name = cleanId(title.text());
            if (name.isBlank() || name.matches("_+")) { wrong.text("It needs a title."); return; }
            if (QuestLibrary.templates().containsKey(DialogManager.CONFIG_NAMESPACE + ":" + name) && !asked[0].equals(name)) {
                asked[0] = name;
                wrong.text("There is one called so. Save once more to replace it.");
                return;
            }
            List<String> ids = nodes.stream().map(GraphNode::id).toList();
            List<EntryEdge> entries = new ArrayList<>(g.entries().stream().filter(e -> ids.contains(e.target())).toList());
            DialogGraph piece = new DialogGraph(Optional.empty(), Optional.empty(), nodes,
                    g.edges().stream().filter(e -> ids.contains(e.fromNode()) && ids.contains(e.toNode())).toList(), entries);
            String quest = QuestLibrary.nodes(piece).stream().map(QuestNode::quest).findFirst().orElse("");
            canvas.closePopups();
            QuestLibrary.ask("template_save", DialogManager.CONFIG_NAMESPACE + ":" + name, Forms.toJson(QuestTemplates.Template.CODEC, new QuestTemplates.Template(
                    Component.literal(title.text().trim()), Component.literal(about.text().trim()), quest, piece)));
        };
        title.onSubmit(ok);
        popup.add(Button.of(80, "Save", ok).size(80, 16)).at(w - 88, h - 24);
        canvas.showPopup(null, popup);
        canvas.focus(title);
    }
}
