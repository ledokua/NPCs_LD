package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;

import java.util.List;

/**
 * An output pin inside a {@link GroupNode}'s sub-graph. Each output pin becomes an output port on the group
 * node (named after the pin's id, ordered top to bottom). A {@code flow} pin lets conversation flow leave the
 * group; a {@code bool} pin exposes an inner condition / gate value on the group node.
 */
public final class OutputPinNode extends GraphNode {
    public static final MapCodec<OutputPinNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            InputPinNode.KIND_CODEC.optionalFieldOf("kind", PortDef.Kind.FLOW).forGetter(n -> n.kind)
    ).apply(i, OutputPinNode::new));

    private final PortDef.Kind kind;

    public OutputPinNode(Common common) {
        this(common, PortDef.Kind.FLOW);
    }

    public OutputPinNode(Common common, PortDef.Kind kind) {
        super(common);
        this.kind = kind;
    }

    public PortDef.Kind kind() { return kind; }

    public OutputPinNode withKind(PortDef.Kind kind) { return new OutputPinNode(common, kind); }

    @Override
    public List<PortDef> ports() {
        // A boolean pin takes a single value wire; several would be ambiguous.
        return List.of(kind == PortDef.Kind.FLOW ? PortDef.flowIn(PortDef.IN) : PortDef.boolIn(PortDef.IN, false));
    }

    @Override
    public NodeType<?> type() { return NodeTypes.OUTPUT; }

    @Override
    public OutputPinNode withPos(NodePos pos) { return new OutputPinNode(common.withPos(pos), kind); }

    @Override
    public OutputPinNode withId(String id) { return new OutputPinNode(common.withId(id), kind); }
}
