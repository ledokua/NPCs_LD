package net.ledok.npcsld.dialog.node;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;


/**
 * A player choice attached to a dialog node; siblings are offered in canvas order (top to bottom). Options hang off a dialog's {@code options} port, optionally
 * through condition / gate nodes: when the branch leading here fails, the option is hidden or shown disabled
 * per {@link LockMode}.
 */
public final class OptionNode extends GraphNode {
    public enum LockMode {
        HIDE, DISABLE;

        public static final Codec<LockMode> CODEC = Codecs.lowercaseEnum(LockMode.class);
    }

    public static final MapCodec<OptionNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            ComponentSerialization.CODEC.fieldOf("text").forGetter(n -> n.text),
            LockMode.CODEC.optionalFieldOf("lock_mode", LockMode.HIDE).forGetter(n -> n.lockMode)
    ).apply(i, OptionNode::new));

    private final Component text;
    private final LockMode lockMode;

    /** Options are offered in canvas order (top to bottom, then left to right). */
    public OptionNode(Common common, Component text, LockMode lockMode) {
        super(common);
        this.text = text;
        this.lockMode = lockMode;
    }

    public static OptionNode of(String id, Component text) {
        return new OptionNode(Common.of(id), text, LockMode.HIDE);
    }

    public Component text() { return text; }
    public LockMode lockMode() { return lockMode; }

    @Override
    public NodeType<?> type() { return NodeTypes.OPTION; }

    @Override
    public OptionNode withPos(NodePos pos) {
        return new OptionNode(common.withPos(pos), text, lockMode);
    }

    @Override
    public OptionNode withId(String id) {
        return new OptionNode(common.withId(id), text, lockMode);
    }
}
