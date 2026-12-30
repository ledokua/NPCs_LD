package net.ledok.npcsld.dialog.node;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.PortDef;
import net.ledok.npcsld.dialog.TypeRegistry;
import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.List;

/** Built-in node types. */
public final class NodeTypes {
    public static final TypeRegistry<NodeType<?>, GraphNode> REGISTRY =
            new TypeRegistry<>("node", NodeType::codec, GraphNode::type);

    public static final NodeType<DialogNode> DIALOG = register("dialog", new NodeType<>(DialogNode.CODEC, List.of(
            PortDef.flowIn(PortDef.IN), PortDef.flowOutMulti(PortDef.OPTIONS), PortDef.flowOut(PortDef.NEXT))));
    public static final NodeType<OptionNode> OPTION = register("option", new NodeType<>(OptionNode.CODEC, List.of(
            PortDef.flowIn(PortDef.IN), PortDef.flowOut(PortDef.NEXT))));
    public static final NodeType<ConditionNode> CONDITION = register("condition", new NodeType<>(ConditionNode.CODEC, List.of(
            PortDef.flowIn(PortDef.IN), PortDef.flowOut(PortDef.TRUE), PortDef.flowOut(PortDef.FALSE), PortDef.boolOut(PortDef.VALUE))));
    public static final NodeType<ActionNode> ACTION = register("action", new NodeType<>(ActionNode.CODEC, List.of(
            PortDef.flowIn(PortDef.IN), PortDef.flowOut(PortDef.NEXT))));
    public static final NodeType<GateNode> GATE = register("gate", new NodeType<>(GateNode.CODEC, List.of(
            PortDef.flowIn(PortDef.IN), PortDef.boolIn(PortDef.INPUTS, true),
            PortDef.flowOut(PortDef.TRUE), PortDef.flowOut(PortDef.FALSE), PortDef.boolOut(PortDef.VALUE))));
    public static final NodeType<WaitNode> WAIT = register("wait", new NodeType<>(WaitNode.CODEC, List.of(
            PortDef.flowIn(PortDef.IN), PortDef.flowOut(PortDef.NEXT))));
    public static final NodeType<WaitForNode> WAIT_FOR = register("wait_for", new NodeType<>(WaitForNode.CODEC, List.of(
            PortDef.flowIn(PortDef.IN), PortDef.flowOut(PortDef.SUCCESS), PortDef.flowOut(PortDef.TIMEOUT))));
    /** Real ports come from the instance's weights; see {@link RandomNode#ports()}. */
    public static final NodeType<RandomNode> RANDOM = register("random", new NodeType<>(RandomNode.CODEC, List.of(
            PortDef.flowIn(PortDef.IN), PortDef.flowOut(RandomNode.portName(0)))));
    /** Real ports come from the instance's exit count; see {@link SplitNode#ports()}. */
    public static final NodeType<SplitNode> SPLIT = register("split", new NodeType<>(SplitNode.CODEC, List.of(
            PortDef.flowIn(PortDef.IN), PortDef.flowOut(SplitNode.portName(0)))));
    /** Real ports come from the instance's input count; see {@link MergeNode#ports()}. */
    public static final NodeType<MergeNode> MERGE = register("merge", new NodeType<>(MergeNode.CODEC, List.of(
            PortDef.flowIn(MergeNode.portName(0)), PortDef.flowOut(PortDef.NEXT))));
    public static final NodeType<NoteNode> NOTE = register("note", new NodeType<>(NoteNode.CODEC, List.of()));
    public static final NodeType<PassiveEntryNode> PASSIVE_ENTRY = register("passive_entry", new NodeType<>(
            PassiveEntryNode.CODEC, List.of(PortDef.flowOut(PortDef.NEXT))));
    public static final NodeType<BubbleNode> BUBBLE = register("bubble", new NodeType<>(BubbleNode.CODEC, List.of(
            PortDef.flowIn(PortDef.IN), PortDef.boolIn(BubbleNode.VISIBLE, true), PortDef.flowOut(PortDef.NEXT))));
    /** A group's real ports come from the pin nodes in its sub-graph; see {@link GroupNode#ports()}. */
    public static final NodeType<GroupNode> GROUP = register("group", new NodeType<>(GroupNode.CODEC, List.of()));
    public static final NodeType<InputPinNode> INPUT = register("input", new NodeType<>(InputPinNode.CODEC, List.of(
            PortDef.flowOutMulti(PortDef.OUT))));
    public static final NodeType<OutputPinNode> OUTPUT = register("output", new NodeType<>(OutputPinNode.CODEC, List.of(
            PortDef.flowIn(PortDef.IN))));
    public static final NodeType<QuestStartNode> QUEST_START = register("quest_start", new NodeType<>(QuestStartNode.CODEC, QuestStartNode.PORTS));
    public static final NodeType<QuestStepNode> QUEST_STEP = register("quest_step", new NodeType<>(QuestStepNode.CODEC, QuestStepNode.PORTS));
    public static final NodeType<QuestEndNode> QUEST_END = register("quest_end", new NodeType<>(QuestEndNode.CODEC, QuestEndNode.PORTS));
    public static final NodeType<QuestFailNode> QUEST_FAIL = register("quest_fail", new NodeType<>(QuestFailNode.CODEC, QuestFailNode.PORTS));

    private NodeTypes() {}

    public static <T extends GraphNode> NodeType<T> register(ResourceLocation id, NodeType<T> type) {
        return REGISTRY.register(id, type);
    }

    private static <T extends GraphNode> NodeType<T> register(String path, NodeType<T> type) {
        return register(NpcsLd.id(path), type);
    }

    public static Collection<NodeType<?>> all() { return REGISTRY.all(); }

    public static void bootstrap() {}
}
