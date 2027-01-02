package net.ledok.npcsld.quest;

import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.PortDef;
import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.node.ActionNode;
import net.ledok.npcsld.dialog.node.BubbleNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.node.QuestEndNode;
import net.ledok.npcsld.dialog.node.QuestFailNode;
import net.ledok.npcsld.dialog.node.QuestNode;
import net.ledok.npcsld.dialog.node.QuestStartNode;
import net.ledok.npcsld.dialog.node.QuestStepNode;
import net.ledok.npcsld.npc.NpcPresets;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Every quest there is, gathered from the quest nodes of all dialogs and their groups. Built anew whenever the dialogs are
 * loaded or one is saved; never changed in between, so a reference may be kept for as long as one looks at it.
 */
public final class QuestIndex {
    /** A node's address: the dialog, the groups on the way in, the node. */
    public record Ref(ResourceLocation graph, List<String> path, String node) {
        @Override
        public String toString() { return graph + " → " + (path.isEmpty() ? "" : String.join("/", path) + "/") + node; }
    }

    /**
     * @param advances the way on is wired, so the step ends by itself when its objectives are done
     * @param whole    false when its file could be read only in part: what it asks for is not known then, and nobody can be done with it
     * @param asks     per objective, what is counted for it, in short; however much of it is wanted is no part of that
     */
    public record Step(Ref ref, int number, QuestStage stage, boolean advances, boolean whole, List<Integer> asks) {
        private static Step of(Ref ref, int number, QuestStage stage, boolean advances, boolean whole) {
            return new Step(ref, number, stage, advances, whole, stage.objectives().stream().map(o -> inShort(o.condition())).toList());
        }

        private static int inShort(Condition c) {
            var json = Condition.CODEC.encodeStart(net.ledok.npcsld.dialog.DialogManager.ops(), c).result().orElse(null);
            if (json == null) return 0;
            if (json.isJsonObject()) for (String much : List.of("amount", "count", "hp", "seconds")) json.getAsJsonObject().remove(much);
            return json.hashCode();
        }
    }

    /** What the actions behind an ending will give, as far as they can say. */
    public record Rewards(List<ItemStack> items, List<Component> notes) {}

    /** @param from the least step it can be reached in */
    public record End(Ref ref, QuestEndNode node, Rewards rewards, int from) {}

    public record Fail(Ref ref, QuestFailNode node) {}

    /** One quest. {@code start} is null for a quest that no node starts, which can't be taken at all. */
    public static final class Quest {
        private final String id;
        private @Nullable Ref startRef;
        private @Nullable QuestStartNode start;
        private final TreeMap<Integer, Step> steps = new TreeMap<>();
        private final List<End> ends = new ArrayList<>();
        private final List<Fail> fails = new ArrayList<>();

        private Quest(String id) { this.id = id; }

        public String id() { return id; }
        public @Nullable QuestStartNode start() { return start; }
        public @Nullable Ref startRef() { return startRef; }
        public TreeMap<Integer, Step> steps() { return steps; }
        public @Nullable Step step(int number) { return steps.get(number); }
        public int lastStep() { return steps.isEmpty() ? QuestNode.FIRST_STEP : steps.lastKey(); }
        public List<End> ends() { return ends; }
        public List<Fail> fails() { return fails; }
        public @Nullable End ending(String outcome) {
            return ends.stream().filter(e -> e.node().outcome().equals(outcome)).findFirst().orElse(null);
        }
        public QuestStartNode.Rules rules() { return start == null ? QuestStartNode.Rules.DEFAULT : start.rules(); }

        /** The name for makers: the title without its formatting, or the id. */
        public String label() {
            String t = start == null ? "" : start.about().title().getString();
            return t.isBlank() ? id : t;
        }
    }

    private static final QuestIndex EMPTY = new QuestIndex();
    private static QuestIndex current = EMPTY;

    private final Map<String, Quest> quests = new LinkedHashMap<>();
    /** Which quests cannot go with which, both ways round. */
    private final Map<String, Set<String>> closed = new HashMap<>();
    /** dialog → itself and every dialog from which {@code open_dialog} leads there. */
    private final Map<ResourceLocation, Set<ResourceLocation>> leadingTo = new HashMap<>();
    /** Quests with trouble that shows only when all dialogs are seen together. */
    private final List<String> problems = new ArrayList<>();

    private QuestIndex() {}

    public static QuestIndex get() { return current; }

    /** From the dialog loader, whenever the dialogs changed. */
    public static void rebuild(Map<ResourceLocation, DialogGraph> graphs) {
        current = build(graphs);
        current.quests.forEach((id, q) -> q.steps.forEach((number, step) -> LAST_SEEN.put(id + "@" + number, step.ref().graph())));
    }

    /** The dialog each step was in when it was last there. */
    private static final Map<String, ResourceLocation> LAST_SEEN = new HashMap<>();

    /** Whether a step that isn't there may come back, because the file it is in can't be read just now. */
    static boolean outOfReach(String quest, int step) {
        ResourceLocation in = LAST_SEEN.get(quest + "@" + step);
        return in != null ? DialogManager.get().isDamaged(in) : DialogManager.get().anyDamaged();
    }

    public static QuestIndex build(Map<ResourceLocation, DialogGraph> graphs) {
        QuestIndex index = new QuestIndex();
        graphs.forEach((id, g) -> index.scan(id, List.of(), g));
        index.quests.values().forEach(index::link);
        Map<ResourceLocation, Set<ResourceLocation>> opens = new HashMap<>();
        graphs.forEach((id, g) -> opens.put(id, NpcPresets.referencedDialogs(g)));
        for (ResourceLocation from : graphs.keySet()) {
            Set<ResourceLocation> seen = new HashSet<>();
            List<ResourceLocation> todo = new ArrayList<>(List.of(from));
            while (!todo.isEmpty()) {
                ResourceLocation at = todo.remove(todo.size() - 1);
                if (!seen.add(at)) continue;
                index.leadingTo.computeIfAbsent(at, k -> new HashSet<>()).add(from);
                todo.addAll(opens.getOrDefault(at, Set.of()));
            }
        }
        index.check();
        return index;
    }

    public Map<String, Quest> quests() { return quests; }
    public @Nullable Quest quest(String id) { return quests.get(id); }
    public Set<String> closedBy(String quest) { return closed.getOrDefault(quest, Set.of()); }
    public Set<ResourceLocation> leadingTo(ResourceLocation dialog) { return leadingTo.getOrDefault(dialog, Set.of(dialog)); }
    /** "quest: what is wrong", for the log, the commands and the editor's overview. */
    public List<String> problems() { return problems; }

    /** Whether a quest comes after another one, at once or further on. */
    public boolean comesAfter(String quest, String other) {
        Set<String> seen = new HashSet<>();
        List<String> todo = new ArrayList<>(List.of(quest));
        while (!todo.isEmpty()) {
            Quest q = quests.get(todo.remove(todo.size() - 1));
            if (q == null || !seen.add(q.id)) continue;
            if (q.rules().after().contains(other)) return true;
            todo.addAll(q.rules().after());
        }
        return false;
    }

    // ---------------------------------------------------------------- building

    private Quest of(String id) { return quests.computeIfAbsent(id, Quest::new); }

    private void scan(ResourceLocation graphId, List<String> path, DialogGraph g) {
        for (GraphNode n : g.nodes().values()) {
            Ref ref = new Ref(graphId, path, n.id());
            switch (n) {
                case GroupNode grp -> {
                    List<String> inner = new ArrayList<>(path);
                    inner.add(grp.id());
                    if (inner.size() <= 16) scan(graphId, List.copyOf(inner), grp.graph());
                }
                case QuestStartNode s -> {
                    Quest q = of(s.quest());
                    if (q.start != null) {
                        problems.add(s.quest() + ": started in two places, " + q.startRef + " and " + ref + "; only the first counts");
                        continue;
                    }
                    q.start = s;
                    q.startRef = ref;
                    put(q, Step.of(ref, QuestNode.FIRST_STEP, s.stage(), wired(g, s.id()), !s.incomplete()));
                }
                case QuestStepNode s -> put(of(s.quest()), Step.of(ref, s.step(), s.stage(), wired(g, s.id()), !s.incomplete()));
                case QuestEndNode e -> of(e.quest()).ends.add(new End(ref, e, rewards(g, e.id()), 0));
                case QuestFailNode f -> of(f.quest()).fails.add(new Fail(ref, f));
                default -> {}
            }
        }
    }

    private void put(Quest q, Step step) {
        Step old = q.steps.putIfAbsent(step.number(), step);
        if (old == null) return;
        // The start is step 1 whatever order the dialogs were read in.
        if (step.ref().equals(q.startRef)) q.steps.put(step.number(), step);
        problems.add(q.id + ": step " + step.number() + " is described twice, in " + old.ref() + " and " + step.ref());
    }

    private static boolean wired(DialogGraph g, String node) {
        return !g.outgoing(node, QuestNode.ADVANCED).isEmpty();
    }

    /** Once all steps are known: an ending that doesn't say belongs to the last of them. */
    private void link(Quest q) {
        q.ends.replaceAll(e -> new End(e.ref(), e.node(), e.rewards(), e.node().ending().fromStep().orElse(q.lastStep())));
        for (String other : q.rules().closes()) {
            if (other.equals(q.id)) continue;
            closed.computeIfAbsent(q.id, k -> new HashSet<>()).add(other);
            closed.computeIfAbsent(other, k -> new HashSet<>()).add(q.id);
        }
    }

    /** The gifts along the plain way on from a node: through what is said, up to the first fork. */
    private static Rewards rewards(DialogGraph g, String from) {
        List<ItemStack> items = new ArrayList<>();
        List<Component> notes = new ArrayList<>();
        String at = g.next(from, PortDef.NEXT).orElse(null);
        for (int i = 0; i < 24 && at != null; i++) {
            GraphNode n = g.node(at);
            if (n instanceof ActionNode a) for (Action action : a.actions()) action.describeReward(items, notes);
            else if (!(n instanceof DialogNode) && !(n instanceof BubbleNode)) break;
            at = g.next(at, PortDef.NEXT).orElse(null);
        }
        return new Rewards(List.copyOf(items), List.copyOf(notes));
    }

    /** The conditions the answer to a question about a quest depends on, whichever dialogs they stand in. */
    private List<Condition> behind(QuestChecks.Question ask) {
        Quest q = quests.get(ask.quest());
        if (q == null) return List.of();
        return ask.ready() ? q.steps.values().stream().flatMap(s -> QuestChecks.conditions(s.stage()).stream()).toList() : q.rules().requires();
    }

    private void check() {
        for (Quest q : quests.values()) {
            if (q.start == null) problems.add(q.id + ": nothing starts it; add a quest_start node");
            else if (q.ends.isEmpty()) problems.add(q.id + ": nothing ends it; add a quest_end node");
            for (String other : q.rules().after()) if (!quests.containsKey(other)) problems.add(q.id + ": comes after an unknown quest '" + other + "'");
            for (String other : q.rules().closes()) if (!quests.containsKey(other)) problems.add(q.id + ": closes an unknown quest '" + other + "'");
            if (comesAfter(q.id, q.id)) problems.add(q.id + ": comes after itself in the end, so nobody can ever take it");
            for (boolean ready : new boolean[] { false, true }) {
                List<QuestChecks.Question> circle = QuestChecks.circle(new QuestChecks.Question(q.id, ready), this::behind);
                if (!circle.isEmpty()) problems.add(q.id + ": " + QuestChecks.waitsForItself(circle));
            }
            Set<String> outcomes = new HashSet<>();
            for (End e : q.ends) if (!outcomes.add(e.node().outcome())) problems.add(q.id + ": two endings are called '" + e.node().outcome() + "'");
        }
    }
}
