package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.condition.FlagCondition;
import net.ledok.npcsld.dialog.node.ActionNode;
import net.ledok.npcsld.dialog.node.ConditionNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GateNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.node.NodeType;
import net.ledok.npcsld.dialog.node.NodeTypes;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Default instances for the palette / "add node" menu. */
public final class NodeFactory {
    public record Entry(String label, NodeType<?> type, int color) {}

    private static final List<Entry> PALETTE_ENTRIES = new java.util.ArrayList<>(List.of(
            new Entry("Dialog", NodeTypes.DIALOG, 0xFF3A86FF),
            new Entry("Option", NodeTypes.OPTION, 0xFF06D6A0),
            new Entry("Condition", NodeTypes.CONDITION, 0xFFFFB703),
            new Entry("Action", NodeTypes.ACTION, 0xFFEF476F),
            new Entry("Gate", NodeTypes.GATE, 0xFF9B5DE5),
            new Entry("Wait", NodeTypes.WAIT, 0xFF48CAE4),
            new Entry("Wait For", NodeTypes.WAIT_FOR, 0xFF00B4D8),
            new Entry("Random", NodeTypes.RANDOM, 0xFFFF6392),
            new Entry("Split", NodeTypes.SPLIT, 0xFFFFA07A),
            new Entry("Merge", NodeTypes.MERGE, 0xFF7FB3D5),
            new Entry("Note", NodeTypes.NOTE, 0xFFFFE066),
            new Entry("Passive Entry", NodeTypes.PASSIVE_ENTRY, 0xFF80ED99),
            new Entry("Bubble", NodeTypes.BUBBLE, 0xFF9BF6FF),
            new Entry("Group", NodeTypes.GROUP, 0xFF8D99AE),
            new Entry("Input", NodeTypes.INPUT, 0xFFFFD166),
            new Entry("Output", NodeTypes.OUTPUT, 0xFFF4845F),
            new Entry("Quest", NodeTypes.QUEST_START, 0xFFFFC94A),
            new Entry("Quest step", NodeTypes.QUEST_STEP, 0xFFE8B04A),
            new Entry("Quest end", NodeTypes.QUEST_END, 0xFF7FC97F),
            new Entry("Quest fails", NodeTypes.QUEST_FAIL, 0xFFE0726B)));

    /** The nodes quests are made of stand in a menu of their own. */
    public static boolean isQuest(NodeType<?> type) {
        return type == NodeTypes.QUEST_START || type == NodeTypes.QUEST_STEP || type == NodeTypes.QUEST_END || type == NodeTypes.QUEST_FAIL;
    }

    /** The quest a new node most likely belongs to: the dialog's only or last one, else one named after the dialog. */
    private static String questFor(EditorModel model, boolean fresh) {
        List<net.ledok.npcsld.dialog.node.QuestNode> have = QuestLibrary.nodes(model.root());
        if (!fresh && !have.isEmpty()) return have.get(have.size() - 1).quest();
        String base = model.id().getPath().replace('/', '_');
        String id = base;
        for (int i = 2; ; i++) {
            String now = id;
            if (have.stream().noneMatch(q -> q.quest().equals(now)) && !QuestLibrary.quests().containsKey(now)) return now;
            id = base + "_" + i;
        }
    }

    /** One past the last step there is. */
    private static int stepFor(EditorModel model, String quest) {
        int last = 1;
        for (var q : QuestLibrary.nodes(model.root())) {
            if (q.quest().equals(quest) && q instanceof net.ledok.npcsld.dialog.node.QuestStepNode s) last = Math.max(last, s.step());
        }
        var known = QuestLibrary.quests().get(quest);
        if (known != null) for (var s : QuestLibrary.objects(known, "steps")) last = Math.max(last, s.get("step").getAsInt());
        return last + 1;
    }

    /** Read-only view of the add-node palette. */
    public static final List<Entry> PALETTE = java.util.Collections.unmodifiableList(PALETTE_ENTRIES);

    private static final java.util.Map<NodeType<?>, java.util.function.Function<EditorModel, GraphNode>> FACTORIES =
            new java.util.HashMap<>();

    /**
     * Addon API: add a node type to the palette with a factory producing its default instance (position is
     * applied afterwards). Runtime-wise, unknown node types pass flow straight through their 'next' port;
     * give them behavior via conditions/actions or ask for a runtime hook.
     */
    public static void registerNode(Entry entry, java.util.function.Function<EditorModel, GraphNode> factory) {
        PALETTE_ENTRIES.add(entry);
        FACTORIES.put(entry.type(), factory);
    }

    public static final int ENTRY_COLOR = 0xFFFFD166;

    /** Pins are created from the side rails' ⊕ buttons, never from the add-node menus. */
    public static boolean availableAt(NodeType<?> type, boolean insideGroup) {
        return type != NodeTypes.INPUT && type != NodeTypes.OUTPUT;
    }

    /** Ports a freshly created node of this type will have (groups spawn with one in / one out pin). */
    public static List<net.ledok.npcsld.dialog.PortDef> templatePorts(NodeType<?> type) {
        if (type == NodeTypes.GROUP) return List.of(net.ledok.npcsld.dialog.PortDef.flowIn("in"), net.ledok.npcsld.dialog.PortDef.flowOut("out"));
        return type.ports();
    }

    private NodeFactory() {}

    public static int colorOf(NodeType<?> type) {
        for (Entry e : PALETTE) if (e.type() == type) return e.color();
        return 0xFF808080;
    }

    public static String labelOf(NodeType<?> type) {
        for (Entry e : PALETTE) if (e.type() == type) return e.label();
        return NodeTypes.REGISTRY.idOf(type).getPath();
    }

    public static GraphNode create(NodeType<?> type, EditorModel model, NodePos pos) {
        var custom = FACTORIES.get(type);
        if (custom != null) return custom.apply(model).withPos(pos);
        if (type == NodeTypes.DIALOG) return DialogNode.of(model.freshId("dialog"), Component.literal("New line")).withPos(pos);
        if (type == NodeTypes.OPTION) return OptionNode.of(model.freshId("option"), Component.literal("Choice")).withPos(pos);
        if (type == NodeTypes.CONDITION) return ConditionNode.of(model.freshId("condition"), FlagCondition.isSet("flag")).withPos(pos);
        if (type == NodeTypes.ACTION) return ActionNode.of(model.freshId("action")).withPos(pos);
        if (type == NodeTypes.GATE) return GateNode.of(model.freshId("gate"), GateNode.Mode.AND).withPos(pos);
        if (type == NodeTypes.WAIT) return net.ledok.npcsld.dialog.node.WaitNode.of(model.freshId("wait"), 20).withPos(pos);
        if (type == NodeTypes.WAIT_FOR) return net.ledok.npcsld.dialog.node.WaitForNode.of(model.freshId("wait_for"), FlagCondition.isSet("flag"), 0).withPos(pos);
        if (type == NodeTypes.RANDOM) return net.ledok.npcsld.dialog.node.RandomNode.of(model.freshId("random")).withPos(pos);
        if (type == NodeTypes.SPLIT) return net.ledok.npcsld.dialog.node.SplitNode.of(model.freshId("split")).withPos(pos);
        if (type == NodeTypes.MERGE) return net.ledok.npcsld.dialog.node.MergeNode.of(model.freshId("merge")).withPos(pos);
        if (type == NodeTypes.NOTE) return new net.ledok.npcsld.dialog.node.NoteNode(GraphNode.Common.of(model.freshId("note")), "…").withPos(pos);
        if (type == NodeTypes.PASSIVE_ENTRY) return net.ledok.npcsld.dialog.node.PassiveEntryNode.of(model.freshId("passive")).withPos(pos);
        if (type == NodeTypes.BUBBLE) return net.ledok.npcsld.dialog.node.BubbleNode.of(model.freshId("bubble"), Component.literal("Psst, over here!")).withPos(pos);
        if (type == NodeTypes.GROUP) {
            DialogGraph sub = DialogGraph.builder()
                    .node(new net.ledok.npcsld.dialog.node.InputPinNode(GraphNode.Common.of("in", 60, 120)))
                    .node(new net.ledok.npcsld.dialog.node.OutputPinNode(GraphNode.Common.of("out", 420, 120)))
                    .build();
            return new GroupNode(GraphNode.Common.of(model.freshId("group")), "Group", sub).withPos(pos);
        }
        if (type == NodeTypes.QUEST_START) return new net.ledok.npcsld.dialog.node.QuestStartNode(GraphNode.Common.of(model.freshId("quest_start")), questFor(model, true),
                new net.ledok.npcsld.dialog.node.QuestStartNode.About(Component.literal("New quest"), "side", java.util.Optional.empty(), net.ledok.npcsld.dialog.node.QuestStartNode.Ahead.USUAL, ""),
                net.ledok.npcsld.dialog.node.QuestStartNode.Rules.DEFAULT, net.ledok.npcsld.quest.QuestStage.EMPTY).withPos(pos);
        if (type == NodeTypes.QUEST_STEP) {
            String quest = questFor(model, false);
            return new net.ledok.npcsld.dialog.node.QuestStepNode(GraphNode.Common.of(model.freshId("quest_step")), quest, stepFor(model, quest), false,
                    net.ledok.npcsld.quest.QuestStage.EMPTY).withPos(pos);
        }
        if (type == NodeTypes.QUEST_END) return new net.ledok.npcsld.dialog.node.QuestEndNode(GraphNode.Common.of(model.freshId("quest_end")), questFor(model, false),
                net.ledok.npcsld.dialog.node.QuestEndNode.Ending.DEFAULT).withPos(pos);
        if (type == NodeTypes.QUEST_FAIL) return new net.ledok.npcsld.dialog.node.QuestFailNode(GraphNode.Common.of(model.freshId("quest_fail")), questFor(model, false),
                Component.empty(), java.util.Map.of()).withPos(pos);
        if (type == NodeTypes.INPUT) return new net.ledok.npcsld.dialog.node.InputPinNode(GraphNode.Common.of(model.freshId("in"))).withPos(pos);
        if (type == NodeTypes.OUTPUT) return new net.ledok.npcsld.dialog.node.OutputPinNode(GraphNode.Common.of(model.freshId("out"))).withPos(pos);
        throw new IllegalArgumentException("No factory for " + type);
    }
}
