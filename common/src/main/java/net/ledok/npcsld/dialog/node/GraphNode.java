package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/**
 * Base of every node in a {@link net.ledok.npcsld.dialog.DialogGraph}. Immutable; the editor replaces nodes.
 */
public abstract class GraphNode {
    public static final Codec<GraphNode> CODEC = Codec.lazyInitialized(() -> NodeTypes.REGISTRY.codec());

    /** Fields shared by every node type, spliced into each type's codec. */
    public record Common(String id, NodePos pos, Optional<String> comment) {
        public static final MapCodec<Common> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("id").forGetter(Common::id),
                NodePos.CODEC.optionalFieldOf("pos", NodePos.ZERO).forGetter(Common::pos),
                Codec.STRING.optionalFieldOf("comment").forGetter(Common::comment)
        ).apply(i, Common::new));

        public Common(String id, NodePos pos) { this(id, pos, Optional.empty()); }
        public static Common of(String id) { return new Common(id, NodePos.ZERO); }
        public static Common of(String id, float x, float y) { return new Common(id, new NodePos(x, y)); }
        public Common withPos(NodePos pos) { return new Common(id, pos, comment); }
        public Common withId(String newId) { return new Common(newId, pos, comment); }
        public Common withComment(String c) { return new Common(id, pos, Optional.ofNullable(c)); }
    }

    protected final Common common;

    protected GraphNode(Common common) {
        this.common = common;
    }

    public String id() { return common.id(); }
    public NodePos pos() { return common.pos(); }
    /** Author note, preserved through the editor. */
    public Optional<String> comment() { return common.comment(); }
    public Common common() { return common; }

    public abstract NodeType<?> type();

    /** Port layout; defaults to the type's fixed list. */
    public List<PortDef> ports() {
        return type().ports();
    }

    public Optional<PortDef> port(String name, PortDef.Direction dir) {
        return ports().stream().filter(p -> p.name().equals(name) && p.dir() == dir).findFirst();
    }

    /** Copy with a new position (editor drag). */
    public abstract GraphNode withPos(NodePos pos);

    /** Copy with a new id (paste / rename). Edges are not updated. */
    public abstract GraphNode withId(String id);

    /** A short label for validation messages and the editor. */
    public String describe() {
        return NodeTypes.REGISTRY.idOf(type()).getPath() + " '" + id() + "'";
    }

    @Override
    public String toString() {
        return describe();
    }

    protected static @Nullable <T> T orNull(Optional<T> o) {
        return o.orElse(null);
    }
}
