package net.ledok.npcsld.quest;

import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.GraphValidator.Severity;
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
import net.ledok.npcsld.dialog.node.ConditionNode;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;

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
    public static List<String> all() {
        List<String> out = new ArrayList<>(QuestIndex.get().problems());
        out.addAll(references());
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
