package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;

import java.util.List;
import java.util.Locale;

/**
 * An input pin inside a {@link GroupNode}'s sub-graph. Each input pin becomes an input port on the group node
 * (named after the pin's id, ordered top to bottom). A {@code flow} pin carries conversation flow entering the
 * group; a {@code bool} pin carries a boolean value (an outer condition / gate wired into the group's port is
 * readable from the pin's {@code out} inside).
 */
public final class InputPinNode extends GraphNode {
    static final Codec<PortDef.Kind> KIND_CODEC = Codec.STRING.xmap(
            s -> PortDef.Kind.valueOf(s.toUpperCase(Locale.ROOT)), k -> k.name().toLowerCase(Locale.ROOT));

    public static final MapCodec<InputPinNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            KIND_CODEC.optionalFieldOf("kind", PortDef.Kind.FLOW).forGetter(n -> n.kind)
    ).apply(i, InputPinNode::new));

    private final PortDef.Kind kind;

    public InputPinNode(Common common) {
        this(common, PortDef.Kind.FLOW);
    }

    public InputPinNode(Common common, PortDef.Kind kind) {
        super(common);
        this.kind = kind;
    }

    public PortDef.Kind kind() { return kind; }

    public InputPinNode withKind(PortDef.Kind kind) { return new InputPinNode(common, kind); }

    @Override
    public List<PortDef> ports() {
        return List.of(kind == PortDef.Kind.FLOW ? PortDef.flowOutMulti(PortDef.OUT) : PortDef.boolOut(PortDef.OUT));
    }

    @Override
    public NodeType<?> type() { return NodeTypes.INPUT; }

    @Override
    public InputPinNode withPos(NodePos pos) { return new InputPinNode(common.withPos(pos), kind); }

    @Override
    public InputPinNode withId(String id) { return new InputPinNode(common.withId(id), kind); }
}
