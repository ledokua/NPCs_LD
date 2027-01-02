package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.condition.ConditionType;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.QuestEndNode;
import net.ledok.npcsld.dialog.node.QuestFailNode;
import net.ledok.npcsld.dialog.node.QuestNode;
import net.ledok.npcsld.dialog.node.QuestStartNode;
import net.ledok.npcsld.dialog.node.QuestStepNode;
import net.ledok.npcsld.quest.QuestChecks;
import net.ledok.npcsld.quest.QuestObjective;
import net.ledok.npcsld.quest.QuestStage;
import net.ledok.npcsld.quest.QuestTexts;
import net.ledok.npcsld.util.Parse;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.ContextMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/** The inspector's forms for the four nodes a quest is made of. */
final class QuestForms {
    /** The inspector's own row for a text: Markdown, the big editor, extraction to a lang key. */
    interface Texts { void row(String label, Supplier<Component> current, Consumer<Component> set); }

    private final QuestFields f;
    private final Consumer<UnaryOperator<GraphNode>> edit;
    private final Supplier<GraphNode> node;
    private final Texts texts;
    private final String nodeId;

    private QuestForms(QuestFields f, String nodeId, Consumer<UnaryOperator<GraphNode>> edit, Supplier<GraphNode> node, Texts texts) {
        this.f = f;
        this.nodeId = nodeId;
        // A popup may outlive its node (deleted, or undone): it goes on showing what was there last, and changes nothing.
        GraphNode[] last = { node.get() };
        this.edit = change -> edit.accept(x -> x.getClass() == last[0].getClass() ? change.apply(x) : x);
        this.node = () -> {
            GraphNode now = node.get();
            return now != null && now.getClass() == last[0].getClass() ? last[0] = now : last[0];
        };
        this.texts = texts;
    }

    /** @param rename calls a quest something else all over the open dialog */
    static void build(QuestNode n, QuestFields f, String nodeId, Consumer<UnaryOperator<GraphNode>> edit, Supplier<GraphNode> node,
                      Texts texts, BiConsumer<String, String> rename) {
        QuestForms forms = new QuestForms(f, nodeId, edit, node, texts);
        f.resource("quest", n.quest(), List.of("@quests"), s -> edit.accept(x -> ((QuestNode) x).withQuest(s.trim())));
        if (n instanceof QuestStartNode) {
            f.note("The quest is every node that names it, in any dialog. A player's place in it is the flag of the same name.");
            f.button("Rename the quest in this dialog…", () -> QuestTemplatePopup.askId(f.canvas(), "Rename " + n.quest(),
                    "To the server this is a new quest: whoever has the old one under way loses it, and whoever completed it can take it again.", n.quest(), "Rename",
                    id -> rename.accept(n.quest(), id)));
        } else if (!QuestLibrary.quests().containsKey(n.quest()) && GraphEditorScreen.openQuestNodes().stream()
                .noneMatch(q -> q instanceof QuestStartNode && q.quest().equals(n.quest()))) {
            f.warn("nothing starts a quest called " + n.quest() + " yet");
        }
        f.button("Show the whole quest…", () -> QuestStudioScreen.openQuest(n.quest()));
        switch (n) {
            case QuestStartNode q -> forms.start(q);
            case QuestStepNode q -> forms.step(q);
            case QuestEndNode q -> forms.end(q);
            case QuestFailNode q -> forms.fail(q);
            default -> {}
        }
    }

    // ---------------------------------------------------------------- start

    private void about(UnaryOperator<QuestStartNode.About> change) { edit.accept(x -> ((QuestStartNode) x).withAbout(change.apply(((QuestStartNode) x).about()))); }
    private void rules(UnaryOperator<QuestStartNode.Rules> change) { edit.accept(x -> ((QuestStartNode) x).withRules(change.apply(((QuestStartNode) x).rules()))); }

    private void start(QuestStartNode n) {
        f.heading("In the journal");
        texts.row("title", () -> ((QuestStartNode) node.get()).about().title(), c -> about(a -> a.withTitle(c)));
        f.resource("category", n.about().category(), List.of("story", "side", "event", "contract"), s -> about(a -> a.withCategory(s.trim())));
        f.item("icon (empty = by category)", n.about().icon().map(Object::toString).orElse(""),
                s -> about(a -> a.withIcon(s.isBlank() ? Optional.empty() : Optional.ofNullable(ResourceLocation.tryParse(s.trim())))));

        f.resource("branch of the map (empty = by the NPC it is taken from)", n.about().branch(), List.of("@quest_branches"), s -> about(a -> a.withBranch(s.trim())));
        f.choice("on the journal's map, before the player comes to it", List.of(QuestStartNode.Ahead.values()), n.about().ahead(), a -> switch (a) {
            case USUAL -> "as the server's settings say";
            case SECRET -> "not a trace";
            case OPEN -> "by its name";
        }, a -> about(x -> x.withAhead(a)));

        f.heading("Step 1");
        stage(() -> ((QuestStartNode) node.get()).stage(), change -> edit.accept(x -> ((QuestStartNode) x).withStage(change.apply(((QuestStartNode) x).stage()))));

        f.heading("Who may take it");
        f.ids("after these quests were completed (once is enough)", n.rules().after(), List.of("@quests"), v -> rules(r -> r.withAfter(v)));
        f.label("and only while");
        f.conditions(nodeId, () -> ((QuestStartNode) node.get()).rules().requires(), (v, key) -> f.edit(key, () -> rules(r -> r.withRequires(v))));
        f.ids("cannot go together with", n.rules().closes(), List.of("@quests"), v -> rules(r -> r.withCloses(v)));
        if (!n.rules().closes().isEmpty()) f.note("Taking one fails the other if it is under way, and the answer says so beforehand. There is no way back while this one is under way or completed.");

        f.heading("Rules");
        f.duration("time to finish it, 0 = no hurry", n.rules().timeLimit(), v -> rules(r -> r.withTimeLimit(v)));
        f.toggle("dying fails it", n.rules().failOnDeath(), v -> rules(r -> r.withFailOnDeath(v)));
        again("once completed", n.rules().repeatAfter(), 86400, v -> rules(r -> r.withRepeatAfter(v)));
        again("once failed", n.rules().retryAfter(), 3600, v -> rules(r -> r.withRetryAfter(v)));
        f.choice("before handing it in, players see of reputations", List.of(QuestStartNode.Consequences.values()), n.rules().consequences(), c -> switch (c) {
            case NONE -> "nothing";
            case DIRECTION -> "who will be glad ▲ or offended ▼";
            case NUMBERS -> "how many points";
        }, c -> rules(r -> r.withConsequences(c)));
        f.note("next: the player has the quest. advanced: the step is done — followed by itself, wherever the player is. "
                + "locked: they cannot take it. failed: time ran out, a death, or a quest that closes it — by itself too.");
    }

    /** Never, at once, or after a while. */
    private void again(String when, int seconds, int usual, java.util.function.IntConsumer set) {
        List<String> ways = List.of("never again", "again at once", "again after a while");
        f.choice(when, ways, ways.get(seconds < 0 ? 0 : seconds == 0 ? 1 : 2), s -> s, s -> {
            set.accept(ways.indexOf(s) == 0 ? QuestStartNode.NEVER : ways.indexOf(s) == 1 ? 0 : usual);
            f.rebuild();
        });
        if (seconds > 0) f.duration("after", seconds, v -> set.accept(Math.max(1, v)));
    }

    // ---------------------------------------------------------------- step

    private void step(QuestStepNode n) {
        f.number("step number", n.step(), 2, QuestNode.MAX_STEP, v -> edit.accept(x -> ((QuestStepNode) x).withStep(v)));
        f.toggle("may lead back from a later step", n.back(), v -> edit.accept(x -> ((QuestStepNode) x).withBack(v)));
        f.heading("What is to be done");
        stage(() -> ((QuestStepNode) node.get()).stage(), change -> edit.accept(x -> ((QuestStepNode) x).withStage(change.apply(((QuestStepNode) x).stage()))));
        f.note("next: go on talking. advanced: all is done — followed by itself, wherever the player is.");
    }

    private void stage(Supplier<QuestStage> stage, Consumer<UnaryOperator<QuestStage>> change) {
        texts.row("journal text", () -> stage.get().text(), c -> change.accept(s -> s.withText(c)));
        f.label("objectives (hold ≡ to reorder)");
        Supplier<List<QuestObjective>> get = () -> stage.get().objectives();
        BiConsumer<List<QuestObjective>, Object> set = (l, key) -> f.edit(key, () -> change.accept(s -> s.withObjectives(l)));
        f.stack().item(new EntryListWidget<>(f.inner(), get, (l, key) -> { set.accept(l, key); if (key == null) f.rebuild(); },
                o -> f.fit((o.optional() ? "○ " : "● ") + QuestTexts.of(o).getString(), f.inner() - 84),
                i -> ObjectiveEditor.open(f.canvas(), nodeId, i, get, set, f::rebuild), "(none: the way on leads through a conversation)", "objectives:reorder"));
        Button add = f.button("+ add objective ▾", null);
        add.onClick(() -> objectiveMenu(type -> {
            List<QuestObjective> next = new ArrayList<>(get.get());
            next.add(QuestObjective.of(Forms.defaultCondition(type)));
            set.accept(next, null);
            ObjectiveEditor.open(f.canvas(), nodeId, next.size() - 1, get, set, f::rebuild);
        }).open(f.canvas(), add.localToRoot(0, 16)[0], add.localToRoot(0, 16)[1], add));
        if (get.get().size() > 1) {
            f.choice("the step is done with", List.of(QuestStage.Mode.values()), stage.get().mode(), m -> switch (m) {
                case ALL -> "all of them, in any order";
                case ANY -> "any one of them";
                case IN_ORDER -> "all of them, one after another";
            }, m -> change.accept(s -> s.withMode(m)));
        }
        f.target("the way, when no objective shows one", stage.get().target(), true, t -> change.accept(s -> s.withTarget(t)));
    }

    /** The usual ones by what they are for; the rest under their mods. */
    private static ContextMenu objectiveMenu(Consumer<ConditionType<?>> pick) {
        Map<String, ConditionType<?>> usual = new LinkedHashMap<>();
        usual.put("Bring items", ConditionTypes.ITEM);
        usual.put("Kill", ConditionTypes.KILL);
        usual.put("Go somewhere / to an NPC", ConditionTypes.NEAR);
        usual.put("Hold a place", ConditionTypes.HOLD);
        usual.put("Hide an item somewhere", ConditionTypes.STASH);
        usual.put("Break blocks", ConditionTypes.BLOCK_BROKEN);
        usual.put("Use an item", ConditionTypes.ITEM_USED);
        usual.put("Something you announce", ConditionTypes.EVENT);
        ContextMenu menu = ContextMenu.create().width(170);
        usual.forEach((label, type) -> menu.item(label, () -> pick.accept(type)));
        menu.separator();
        menu.submenu("Any other condition", () -> QuestFields.typeMenu(pick, t -> !usual.containsValue(t) && QuestChecks.canBeObjective(Forms.defaultCondition(t))));
        return menu;
    }

    // ---------------------------------------------------------------- end and failure

    private void ending(UnaryOperator<QuestEndNode.Ending> change) { edit.accept(x -> ((QuestEndNode) x).withEnding(change.apply(((QuestEndNode) x).ending()))); }

    private void end(QuestEndNode n) {
        QuestEndNode.Ending e = n.ending();
        f.note("Whoever has this dialog can be handed the quest. Put one in several NPCs' dialogs, and the first to be handed it is the only one.");
        f.text("this ending's name (empty = the node's id)", e.outcome().orElse(""), s -> ending(v -> v.withOutcome(s.isBlank() ? Optional.empty() : Optional.of(s.trim()))));
        f.reputations("reputation, on completing it here", e.reputation(), m -> ending(v -> v.withReputation(m)));
        texts.row("journal text afterwards", () -> ((QuestEndNode) node.get()).ending().text(), c -> ending(v -> v.withText(c)));
        f.toggle("takes the items that were asked for", e.takeItems(), b -> ending(v -> v.withTakeItems(b)));
        f.toggle("only when everything is done", e.needsReady(), b -> ending(v -> v.withNeedsReady(b)));
        f.toggle("the journal tells of it beforehand", e.listed(), b -> ending(v -> v.withListed(b)));
        f.text("from which step on (empty = the last)", e.fromStep().map(String::valueOf).orElse(""),
                s -> ending(v -> v.withFromStep(s.isBlank() ? Optional.empty() : Optional.of(Math.max(1, Math.min(QuestNode.MAX_STEP, Parse.intOr(s, 1)))))))
                .filter(s -> s.matches("\\d{0,4}"));
        f.target("where to hand it in, if not to whoever has this dialog", e.recipient(), true, t -> ending(v -> v.withRecipient(t)));
        f.note("next: completed — wire the rewards here, the journal shows them by itself. not_ready: something is still missing.");
    }

    private void fail(QuestFailNode n) {
        f.note("Fails the quest if the player has it; the talk goes on through next.");
        texts.row("why, for the journal", () -> ((QuestFailNode) node.get()).text(), c -> edit.accept(x -> ((QuestFailNode) x).withText(c)));
        f.reputations("reputation, on failing it here", n.reputation(), m -> edit.accept(x -> ((QuestFailNode) x).withReputation(m)));
    }
}
