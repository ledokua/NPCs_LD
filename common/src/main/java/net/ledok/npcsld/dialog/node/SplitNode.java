package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;

import java.util.ArrayList;
import java.util.List;

/**
 * Fans the conversation out: every wired exit runs, in port order. Outputs are {@code out1..outN} and the
 * editor always shows one spare, which becomes a real exit when you wire it.
 * <p>
 * The branches share the one conversation, so only one of them can own what the player sees: the first that
 * shows a dialog line or starts a wait claims it, and the later ones still run their actions but cannot
 * replace it. That makes Split a natural fit for a row of Action nodes and a poor one for two Dialog nodes —
 * the validator warns about the second case.
 */
public final class SplitNode extends GraphNode implements ExpandableNode {
    public static final int MAX_EXITS = 32;

    public static final MapCodec<SplitNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            Codec.intRange(1, MAX_EXITS).optionalFieldOf("exits", 2).forGetter(SplitNode::exits)
    ).apply(i, SplitNode::new));

    private final int exits;

    public SplitNode(Common common, int exits) {
        super(common);
        this.exits = Math.max(1, Math.min(MAX_EXITS, exits));
    }

    public static SplitNode of(String id) { return new SplitNode(Common.of(id), 2); }

    /** Number of real exits; there is always one spare after them. */
    public int exits() { return exits; }

    public static String portName(int index) { return "out" + (index + 1); }

    @Override public int slots() { return exits; }
    @Override public String slotPort(int index) { return portName(index); }
    @Override public PortDef.Direction slotDirection() { return PortDef.Direction.OUT; }
    @Override public SplitNode withSlots(int slots) { return new SplitNode(common, slots); }

    /** One flow input plus every exit — and one spare, which the editor turns into a new exit. */
    @Override
    public List<PortDef> ports() {
        List<PortDef> out = new ArrayList<>();
        out.add(PortDef.flowIn(PortDef.IN));
        for (int i = 0; i <= exits; i++) out.add(PortDef.flowOut(portName(i)));
        return out;
    }

    @Override public NodeType<?> type() { return NodeTypes.SPLIT; }
    @Override public SplitNode withPos(NodePos pos) { return new SplitNode(common.withPos(pos), exits); }
    @Override public SplitNode withId(String id) { return new SplitNode(common.withId(id), exits); }
}
