package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;

import java.util.ArrayList;
import java.util.List;

/**
 * A junction: several wires arrive on {@code in1..inN} and the flow leaves through the single {@code next},
 * whichever one it came in by. The editor shows one spare input, which becomes a real one when you wire it.
 * <p>
 * Flow inputs already accept several wires each, so this adds no capability — it buys readability. Instead
 * of a dozen wires converging on one node's {@code in} dot, each gets its own landing point.
 */
public final class MergeNode extends GraphNode implements ExpandableNode {
    public static final int MAX_INPUTS = 32;

    public static final MapCodec<MergeNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            Codec.intRange(1, MAX_INPUTS).optionalFieldOf("inputs", 2).forGetter(MergeNode::inputs)
    ).apply(i, MergeNode::new));

    private final int inputs;

    public MergeNode(Common common, int inputs) {
        super(common);
        this.inputs = Math.max(1, Math.min(MAX_INPUTS, inputs));
    }

    public static MergeNode of(String id) { return new MergeNode(Common.of(id), 2); }

    /** Number of real inputs; there is always one spare after them. */
    public int inputs() { return inputs; }

    public static String portName(int index) { return "in" + (index + 1); }

    @Override public int slots() { return inputs; }
    @Override public String slotPort(int index) { return portName(index); }
    @Override public PortDef.Direction slotDirection() { return PortDef.Direction.IN; }
    @Override public MergeNode withSlots(int slots) { return new MergeNode(common, slots); }

    /** Every input — plus one spare, which the editor turns into a new input — and a single output. */
    @Override
    public List<PortDef> ports() {
        List<PortDef> out = new ArrayList<>();
        for (int i = 0; i <= inputs; i++) out.add(PortDef.flowIn(portName(i)));
        out.add(PortDef.flowOut(PortDef.NEXT));
        return out;
    }

    @Override public NodeType<?> type() { return NodeTypes.MERGE; }
    @Override public MergeNode withPos(NodePos pos) { return new MergeNode(common.withPos(pos), inputs); }
    @Override public MergeNode withId(String id) { return new MergeNode(common.withId(id), inputs); }
}
