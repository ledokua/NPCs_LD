package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;

/**
 * Pauses the flow for {@code ticks} game ticks (20 = one second) before continuing via {@code next}.
 * In a conversation the pause happens server-side; in an ambient dialog it paces the bubble loop.
 */
public final class WaitNode extends GraphNode {
    public static final MapCodec<WaitNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            Codec.intRange(1, 20 * 60 * 60).optionalFieldOf("ticks", 20).forGetter(WaitNode::ticks)
    ).apply(i, WaitNode::new));

    private final int ticks;

    public WaitNode(Common common, int ticks) {
        super(common);
        this.ticks = ticks;
    }

    public static WaitNode of(String id, int ticks) {
        return new WaitNode(Common.of(id), ticks);
    }

    public int ticks() { return ticks; }

    public WaitNode withTicks(int ticks) { return new WaitNode(common, ticks); }

    @Override
    public NodeType<?> type() { return NodeTypes.WAIT; }

    @Override
    public WaitNode withPos(NodePos pos) { return new WaitNode(common.withPos(pos), ticks); }

    @Override
    public WaitNode withId(String id) { return new WaitNode(common.withId(id), ticks); }
}
