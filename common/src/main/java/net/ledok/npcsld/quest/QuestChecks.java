package net.ledok.npcsld.quest;

import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.GraphValidator.Severity;
import net.ledok.npcsld.dialog.PortDef;
import net.ledok.npcsld.dialog.action.QuestAction;
import net.ledok.npcsld.dialog.action.QuestDeliverAction;
import net.ledok.npcsld.dialog.action.ReputationAction;
import net.ledok.npcsld.dialog.condition.ClientCondition;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.CountingCondition;
import net.ledok.npcsld.dialog.condition.NpcDistanceCondition;
import net.ledok.npcsld.dialog.condition.QuestCondition;
import net.ledok.npcsld.dialog.condition.ReputationCondition;
import net.ledok.npcsld.dialog.condition.TalkedAgainCondition;
import net.ledok.npcsld.dialog.condition.TalkingCondition;
import net.ledok.npcsld.dialog.condition.WaitOnlyCondition;
import net.ledok.npcsld.dialog.node.ActionNode;
import net.ledok.npcsld.dialog.node.BubbleNode;
import net.ledok.npcsld.dialog.node.ConditionNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.node.QuestEndNode;
import net.ledok.npcsld.dialog.node.QuestFailNode;
import net.ledok.npcsld.dialog.node.QuestNode;
import net.ledok.npcsld.dialog.node.QuestStartNode;
import net.ledok.npcsld.dialog.node.QuestStepNode;
import net.ledok.npcsld.dialog.node.WaitForNode;
import net.ledok.npcsld.reputation.ReputationManager;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** What can be wrong with quests: node by node for the validator, and all together for whoever wants to be sure. */
public final class QuestChecks {
    private QuestChecks() {}

    /** One node on its own. Nothing here needs another file, so it is as good in the editor as on the server. */
    public static void node(DialogGraph g, GraphNode n, BiConsumer<Severity, String> out) {
        switch (n) {
            case ConditionNode c -> outside(c.condition(), "a condition node", out);
            case WaitForNode w -> w.conditions().forEach(c -> outside(c, "a wait-for", out));
            case ActionNode a -> a.actions().forEach(action -> {
                String quest = action instanceof QuestAction q ? q.quest() : action instanceof QuestDeliverAction d ? d.quest() : null;
                if (quest != null && !QuestNode.validId(quest)) out.accept(Severity.ERROR, badId(quest));
            });
            default -> {}
        }
        if (!(n instanceof QuestNode q)) return;
        if (!QuestNode.validId(q.quest())) out.accept(Severity.ERROR, badId(q.quest()));
        switch (q) {
            case QuestStartNode s -> {
                if (s.about().title().getString().isBlank()) out.accept(Severity.WARNING, "the quest has no title — the journal will show its id");
                s.rules().requires().forEach(c -> outside(c, "'requires'", out));
                List<Question> circle = circle(new Question(s.quest(), false), ask -> !ask.ready() && ask.quest().equals(s.quest()) ? s.rules().requires() : behind(g, ask));
                if (!circle.isEmpty()) out.accept(Severity.ERROR, waitsForItself(circle));
                stage(g, n, s.stage(), out);
                if (g.outgoing(n.id(), QuestStartNode.FAILED_PORT).isEmpty() && s.rules().timeLimit() > 0 && s.rules().retryAfter() < 0) {
                    out.accept(Severity.WARNING, "running out of time ends the quest for good: give 'failed' something to say, or allow a retry");
                }
            }
            case QuestStepNode s -> {
                if (s.step() == QuestNode.FIRST_STEP) out.accept(Severity.ERROR, "step 1 is the quest's start: number the steps from 2");
                stage(g, n, s.stage(), out);
            }
            case QuestEndNode e -> {
                e.ending().recipient().flatMap(QuestTarget::problem).ifPresent(p -> out.accept(Severity.ERROR, "'recipient' " + p));
                if (e.ending().needsReady() && g.outgoing(n.id(), QuestEndNode.NOT_READY).isEmpty()) {
                    out.accept(Severity.WARNING, "'not_ready' is not wired — the conversation just ends for a player who is not done yet");
                }
                String line = null;
                for (GraphNode at : plainWay(g, n.id(), PortDef.NEXT)) {
                    if (at instanceof DialogNode && line == null) line = at.id();
                    if (line != null && at instanceof ActionNode a && gives(a)) {
                        out.accept(Severity.WARNING, "the rewards in '" + at.id() + "' come after the line '" + line
                                + "' — a player who closes that line goes without them; give first, talk after");
                        break;
                    }
                }
            }
            case QuestFailNode f -> {}
            default -> {}
        }
    }

    private static String badId(String id) {
        return id.isBlank() ? "no quest id — give it one, the same in every node of the quest"
                : "bad quest id '" + id + "': up to 64 of a-z 0-9 _ . - and neither 'completed' nor 'failed'";
    }

    /** What only ever holds during a conversation, so no objective can ask for it. */
    private static boolean onlyInTalk(Condition c) {
        return c instanceof ClientCondition || c instanceof TalkedAgainCondition || c instanceof TalkingCondition || c instanceof NpcDistanceCondition;
    }

    /** Whether a condition can be an objective at all; for whoever offers them. */
    public static boolean canBeObjective(Condition c) {
        return !onlyInTalk(c) && (!(c instanceof WaitOnlyCondition) || c instanceof CountingCondition);
    }

    /** Whether a condition can be tested at any time, with nobody talking: for {@code requires} and {@code visible_when}. */
    public static boolean canAlwaysBeAsked(Condition c) {
        return !onlyInTalk(c) && !(c instanceof WaitOnlyCondition);
    }

    private static void stage(DialogGraph g, GraphNode n, QuestStage stage, BiConsumer<Severity, String> out) {
        stage.target().flatMap(QuestTarget::problem).ifPresent(p -> out.accept(Severity.ERROR, "'target' " + p));
        if (stage.objectives().isEmpty() && !g.outgoing(n.id(), QuestNode.ADVANCED).isEmpty()) {
            out.accept(Severity.WARNING, "'advanced' is wired but there are no objectives — the quest moves on at once");
        }
        if (n instanceof QuestNode q && idle(stage) && comesBack(g, q)) {
            out.accept(Severity.ERROR, "'advanced' leads back to this step past others with nothing to do — the quest would go round for ever; give one of them an objective");
        }
        if (n instanceof QuestNode q) {
            List<Question> circle = circle(new Question(q.quest(), true), ask -> ask.ready() && ask.quest().equals(q.quest()) ? conditions(stage) : behind(g, ask));
            if (!circle.isEmpty()) out.accept(Severity.ERROR, waitsForItself(circle));
        }
        Set<String> ids = new LinkedHashSet<>();
        for (int i = 0; i < stage.objectives().size(); i++) {
            QuestObjective o = stage.objectives().get(i);
            String at = "objective " + (i + 1) + ": ";
            Condition c = o.condition();
            if (onlyInTalk(c)) {
                out.accept(Severity.ERROR, at + "this condition only means something during a conversation, so it can never be done");
            } else if (c instanceof WaitOnlyCondition && !(c instanceof CountingCondition)) {
                out.accept(Severity.ERROR, at + "this condition only works inside a Wait For node");
            }
            if (c instanceof net.ledok.npcsld.dialog.condition.EntityKilledCondition && QuestSettings.get().shareKills() > 0) {
                out.accept(Severity.WARNING, at + "'entity_killed' counts the player's own kills only, whatever 'share_kills' says; 'kill' counts shared ones too");
            }
            if (o.handIn() && !(c instanceof net.ledok.npcsld.dialog.condition.ItemCondition)) {
                out.accept(Severity.WARNING, at + "'hand_in' is for an item condition; here it does nothing");
            }
            if (o.text().filter(t -> !t.getString().isBlank()).isEmpty() && QuestTexts.describe(c).isEmpty()) {
                out.accept(Severity.WARNING, at + "has no text, and this condition can't be put into words by itself");
            }
            if (o.id().isPresent() && !ids.add(o.id().get())) out.accept(Severity.WARNING, at + "another one here has the id '" + o.id().get() + "' too");
            o.target().flatMap(QuestTarget::problem).ifPresent(p -> out.accept(Severity.ERROR, at + "'target' " + p));
            QuestFeed.at(o).flatMap(QuestTarget::problem).ifPresent(p -> out.accept(Severity.ERROR, at + "'at' " + p));
        }
        if (!stage.objectives().isEmpty() && stage.objectives().stream().allMatch(QuestObjective::optional)) {
            out.accept(Severity.WARNING, "all objectives are optional — the step counts as done from the start");
        }
    }

    /** Nothing in it has to be done. */
    private static boolean idle(QuestStage stage) { return stage.objectives().stream().allMatch(QuestObjective::optional); }

    /** The nodes one after another from a port, as long as there is but one way: through lines, actions and quest steps. */
    private static List<GraphNode> plainWay(DialogGraph g, String from, String port) {
        List<GraphNode> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        GraphNode at = g.next(from, port).map(g::node).orElse(null);
        while (at != null && seen.add(at.id())) {
            out.add(at);
            if (!(at instanceof ActionNode || at instanceof DialogNode || at instanceof BubbleNode || at instanceof QuestStepNode)) break;
            at = g.next(at.id(), PortDef.NEXT).map(g::node).orElse(null);
        }
        return out;
    }

    private static boolean gives(ActionNode a) {
        List<net.minecraft.world.item.ItemStack> items = new ArrayList<>();
        List<net.minecraft.network.chat.Component> notes = new ArrayList<>();
        a.actions().forEach(x -> x.describeReward(items, notes));
        return !items.isEmpty() || !notes.isEmpty();
    }

    /** Whether steps that ask for nothing send the player round to the one they started from. */
    private static boolean comesBack(DialogGraph g, QuestNode from) {
        Set<String> seen = new HashSet<>();
        QuestNode at = from;
        while (at != null && seen.add(at.id())) {
            QuestStepNode next = null;
            for (GraphNode n : plainWay(g, at.id(), QuestNode.ADVANCED)) {
                if (n instanceof DialogNode) break; // it waits to be read
                if (n instanceof QuestStepNode s && s.quest().equals(from.quest()) && (s.back() || s.step() > number(at))) {
                    next = s;
                    break;
                }
            }
            if (next == null || !idle(next.stage())) return false;
            if (next == from) return true;
            at = next;
        }
        return false;
    }

    private static int number(QuestNode n) { return n instanceof QuestStepNode s ? s.step() : QuestNode.FIRST_STEP; }

    /** What one quest asks of another: whether it can be taken, or whether it can be handed in. */
    record Question(String quest, boolean ready) {
        static Optional<Question> of(Condition c) {
            if (!(c instanceof QuestCondition q)) return Optional.empty();
            return switch (q.state()) {
                case AVAILABLE, LOCKED -> Optional.of(new Question(q.quest(), false));
                case READY -> Optional.of(new Question(q.quest(), true));
                default -> Optional.empty();
            };
        }
    }

    static List<Condition> conditions(QuestStage stage) { return stage.objectives().stream().map(QuestObjective::condition).toList(); }

    /** The conditions the answer depends on, as far as this dialog tells: {@code requires}, or the objectives of every step. */
    private static List<Condition> behind(DialogGraph g, Question ask) {
        List<Condition> out = new ArrayList<>();
        for (GraphNode n : g.nodes().values()) {
            if (!(n instanceof QuestNode q) || !q.quest().equals(ask.quest())) continue;
            if (n instanceof QuestStartNode s) out.addAll(ask.ready() ? conditions(s.stage()) : s.rules().requires());
            else if (n instanceof QuestStepNode s && ask.ready()) out.addAll(conditions(s.stage()));
        }
        return out;
    }

    /**
     * The questions that lead one to the next, through {@code requires} and objectives, from this one round to itself; empty
     * when they don't.
     *
     * @param behind the conditions the answer to a question depends on
     */
    static List<Question> circle(Question first, Function<Question, List<Condition>> behind) {
        List<Question> way = new ArrayList<>();
        return asks(first, first, behind, way, new HashSet<>()) ? way : List.of();
    }

    private static boolean asks(Question at, Question sought, Function<Question, List<Condition>> behind, List<Question> way, Set<Question> seen) {
        if (!seen.add(at)) return false;
        way.add(at);
        for (Condition c : behind.apply(at)) {
            Question next = Question.of(c).orElse(null);
            if (next != null && (next.equals(sought) || asks(next, sought, behind, way, seen))) return true;
        }
        way.remove(way.size() - 1);
        return false;
    }

    static String waitsForItself(List<Question> circle) {
        Question first = circle.get(0);
        boolean mixed = circle.stream().anyMatch(q -> q.ready() != first.ready());
        String names = circle.stream().map(Question::quest).collect(java.util.stream.Collectors.joining(" → "));
        return (first.ready() ? "an objective" : "'requires'") + " asks "
                + (circle.size() == 1 ? "the quest itself" : "round in a circle (" + names + " → " + first.quest() + ")")
                + " whether it can be " + (mixed ? "taken or handed in" : first.ready() ? "handed in" : "taken") + ", so there is no answer";
    }

    private static void outside(Condition c, String where, BiConsumer<Severity, String> out) {
        if (c instanceof QuestCounter) out.accept(Severity.WARNING, "this condition is counted by quest objectives — in " + where + " it is always false");
    }

    // ---------------------------------------------------------------- all together

    /** Names that lead nowhere: quests, steps, endings, reputations, levels and dialogs nobody made. One line each. */
    public static List<String> references() {
        List<String> out = new ArrayList<>();
        DialogManager.get().graphs().forEach((id, g) -> scan(id.toString(), g, out, 0));
        return out;
    }

    /** Everything known to be wrong with quests, for the command and the editor's overview. */
    public static List<String> all(net.minecraft.server.MinecraftServer server) {
        List<String> out = new ArrayList<>();
        QuestSettings.problem().ifPresent(out::add);
        out.addAll(QuestIndex.get().problems());
        out.addAll(references());
        for (QuestIndex.Quest q : QuestIndex.get().quests().values()) {
            boolean asks = java.util.stream.Stream.concat(q.rules().requires().stream(), q.steps().values().stream().flatMap(s -> s.stage().objectives().stream()).map(QuestObjective::condition))
                    .anyMatch(c -> c instanceof ReputationCondition r && r.reputation().isEmpty());
            if (asks && QuestPlaces.reputation(server, q, null).isEmpty()) {
                out.add(q.id() + ": asks for a reputation without naming it, and no NPC who gives the quest has one");
            }
        }
        return out;
    }

    private static void scan(String path, DialogGraph g, List<String> out, int depth) {
        for (GraphNode n : g.nodes().values()) {
            String at = path + " → " + n.id() + ": ";
            switch (n) {
                case GroupNode grp when depth < 16 -> scan(path + "/" + n.id(), grp.graph(), out, depth + 1);
                case ConditionNode c -> condition(c.condition(), at, out);
                case WaitForNode w -> w.conditions().forEach(c -> condition(c, at, out));
                case ActionNode a -> a.actions().forEach(action -> {
                    if (action instanceof QuestAction q) quest(q.quest(), at, out);
                    if (action instanceof QuestDeliverAction d) quest(d.quest(), at, out);
                    if (action instanceof ReputationAction r) r.reputation().ifPresent(id -> reputation(id, at, out));
                });
                case QuestStartNode s -> {
                    s.rules().requires().forEach(c -> condition(c, at, out));
                    stage(s.stage(), at, out);
                }
                case QuestStepNode s -> stage(s.stage(), at, out);
                case QuestEndNode e -> {
                    e.ending().reputation().keySet().forEach(id -> reputation(id, at, out));
                    target(e.ending().recipient(), at, out);
                }
                case QuestFailNode f -> f.reputation().keySet().forEach(id -> reputation(id, at, out));
                default -> {}
            }
        }
    }

    private static void stage(QuestStage stage, String at, List<String> out) {
        target(stage.target(), at, out);
        for (QuestObjective o : stage.objectives()) {
            condition(o.condition(), at, out);
            target(o.target(), at, out);
            target(QuestFeed.at(o), at, out);
        }
    }

    private static void target(Optional<QuestTarget> t, String at, List<String> out) {
        t.flatMap(QuestTarget::dialog).filter(d -> DialogManager.get().graph(d) == null)
                .ifPresent(d -> out.add(at + "there is no dialog " + d));
    }

    private static void quest(String quest, String at, List<String> out) {
        if (QuestIndex.get().quest(quest) == null) out.add(at + "there is no quest '" + quest + "'");
    }

    private static void reputation(ResourceLocation id, String at, List<String> out) {
        if (ReputationManager.get().reputation(id) == null) out.add(at + "there is no reputation " + id);
    }

    private static void condition(Condition c, String at, List<String> out) {
        if (c instanceof QuestCondition q) {
            quest(q.quest(), at, out);
            QuestIndex.Quest known = QuestIndex.get().quest(q.quest());
            if (known == null) return;
            q.step().filter(s -> known.step(s) == null).ifPresent(s -> out.add(at + "quest '" + q.quest() + "' has no step " + s));
            q.outcome().filter(o -> known.ending(o) == null).ifPresent(o -> out.add(at + "quest '" + q.quest() + "' has no ending '" + o + "'"));
            q.objective().filter(o -> known.steps().values().stream().noneMatch(s -> s.stage().objectives().stream().anyMatch(x -> x.id().filter(o::equals).isPresent())))
                    .ifPresent(o -> out.add(at + "quest '" + q.quest() + "' has no objective with the id '" + o + "'"));
        }
        if (c instanceof ReputationCondition r) {
            r.reputation().ifPresent(id -> reputation(id, at, out));
            r.reputation().map(ReputationManager.get()::reputation).ifPresent(known -> {
                for (Optional<String> level : List.of(r.level(), r.below())) {
                    level.filter(l -> known.level(l).isEmpty()).ifPresent(l -> out.add(at + r.reputation().get() + " has no level '" + l + "'"));
                }
            });
        }
    }
}
