package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;

import java.util.List;

/**
 * Where an NPC's idle loop starts. The NPC walks from here on its own — no player, no conversation — so
 * {@link BubbleNode}s along the way appear as speech bubbles above its head and {@link WaitNode}s pace them.
 * Reaching the end (or an unwired port) restarts here after {@code restartDelay} ticks.
 * <p>
 * A dialog with a passive entry is its own ambient dialog: the NPC needs no second dialog id.
 */
public final class PassiveEntryNode extends GraphNode {
    public static final MapCodec<PassiveEntryNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            Codec.intRange(1, 20 * 60 * 60).optionalFieldOf("restart_delay", 100).forGetter(PassiveEntryNode::restartDelay)
    ).apply(i, PassiveEntryNode::new));

    private final int restartDelay;

    public PassiveEntryNode(Common common, int restartDelay) {
        super(common);
        this.restartDelay = restartDelay;
    }

    public static PassiveEntryNode of(String id) { return new PassiveEntryNode(Common.of(id), 100); }

    /** Ticks to pause before looping back here after the chain ends. */
    public int restartDelay() { return restartDelay; }

    public PassiveEntryNode withRestartDelay(int ticks) { return new PassiveEntryNode(common, ticks); }

    @Override
    public List<PortDef> ports() { return List.of(PortDef.flowOut(PortDef.NEXT)); }

    @Override
    public NodeType<?> type() { return NodeTypes.PASSIVE_ENTRY; }

    @Override
    public PassiveEntryNode withPos(NodePos pos) { return new PassiveEntryNode(common.withPos(pos), restartDelay); }

    @Override
    public PassiveEntryNode withId(String id) { return new PassiveEntryNode(common.withId(id), restartDelay); }
}
