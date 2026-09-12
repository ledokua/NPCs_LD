package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.condition.Condition;

/**
 * Evaluates a condition. As a flow node it branches to {@code true}/{@code false}; its {@code value} port can also
 * feed a {@link GateNode}.
 */
public final class ConditionNode extends GraphNode {
    public static final MapCodec<ConditionNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            Condition.CODEC.fieldOf("condition").forGetter(n -> n.condition)
    ).apply(i, ConditionNode::new));

    private final Condition condition;

    public ConditionNode(Common common, Condition condition) {
        super(common);
        this.condition = condition;
    }

    public static ConditionNode of(String id, Condition condition) {
        return new ConditionNode(Common.of(id), condition);
    }

    public Condition condition() { return condition; }

    @Override
    public NodeType<?> type() { return NodeTypes.CONDITION; }

    @Override
    public ConditionNode withPos(NodePos pos) {
        return new ConditionNode(common.withPos(pos), condition);
    }

    @Override
    public ConditionNode withId(String id) {
        return new ConditionNode(common.withId(id), condition);
    }
}
