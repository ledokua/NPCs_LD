package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;

import java.util.List;

/** An editor-only sticky note: no ports, never executed — documentation on the canvas. */
public final class NoteNode extends GraphNode {
    public static final MapCodec<NoteNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            Codec.STRING.optionalFieldOf("text", "").forGetter(NoteNode::text)
    ).apply(i, NoteNode::new));

    private final String text;

    public NoteNode(Common common, String text) {
        super(common);
        this.text = text;
    }

    public String text() { return text; }

    public NoteNode withText(String text) { return new NoteNode(common, text); }

    @Override
    public List<PortDef> ports() { return List.of(); }

    @Override
    public NodeType<?> type() { return NodeTypes.NOTE; }

    @Override
    public NoteNode withPos(NodePos pos) { return new NoteNode(common.withPos(pos), text); }

    @Override
    public NoteNode withId(String id) { return new NoteNode(common.withId(id), text); }
}
