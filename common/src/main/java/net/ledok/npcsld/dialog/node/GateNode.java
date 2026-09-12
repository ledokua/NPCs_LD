package net.ledok.npcsld.dialog.node;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;

/**
 * Combines the boolean {@code value} outputs of condition/gate nodes wired into {@code inputs} with AND / OR / XOR,
 * then branches to {@code true}/{@code false} like a condition node. Its own {@code value} port lets gates nest.
 */
public final class GateNode extends GraphNode {
    public enum Mode {
        AND, OR, XOR, NOT;

        public static final Codec<Mode> CODEC = Codecs.lowercaseEnum(Mode.class);

        public boolean combine(boolean[] values) {
            return switch (this) {
                case AND -> { for (boolean v : values) if (!v) yield false; yield true; }
                case OR -> { for (boolean v : values) if (v) yield true; yield false; }
                case XOR -> { int n = 0; for (boolean v : values) if (v) n++; yield n == 1; }
                case NOT -> { for (boolean v : values) if (v) yield false; yield true; } // true when no input is true
            };
        }
    }

    public static final MapCodec<GateNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            Mode.CODEC.fieldOf("mode").forGetter(n -> n.mode)
    ).apply(i, GateNode::new));

    private final Mode mode;

    public GateNode(Common common, Mode mode) {
        super(common);
        this.mode = mode;
    }

    public static GateNode of(String id, Mode mode) {
        return new GateNode(Common.of(id), mode);
    }

    public Mode mode() { return mode; }

    @Override
    public NodeType<?> type() { return NodeTypes.GATE; }

    @Override
    public GateNode withPos(NodePos pos) {
        return new GateNode(common.withPos(pos), mode);
    }

    @Override
    public GateNode withId(String id) {
        return new GateNode(common.withId(id), mode);
    }
}
