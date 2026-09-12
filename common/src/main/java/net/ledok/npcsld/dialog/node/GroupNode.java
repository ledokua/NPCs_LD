package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.Edge;
import net.ledok.npcsld.dialog.EntryEdge;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * A nested sub-graph with its own title and canvas. The group's ports are defined by the {@link InputPinNode}
 * and {@link OutputPinNode} nodes inside it: each pin becomes an external port named after the pin's id,
 * ordered top to bottom by the pin's position. Flow entering a port continues at that input pin; flow reaching
 * an output pin leaves through the matching port. Keeps large quest NPCs readable.
 */
public final class GroupNode extends GraphNode {
    public static final MapCodec<GroupNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            Codec.STRING.optionalFieldOf("title", "Group").forGetter(n -> n.title),
            DialogGraph.CODEC.fieldOf("graph").forGetter(n -> n.graph)
    ).apply(i, (common, title, graph) -> new GroupNode(common, title, migrate(graph))));

    private final String title;
    private final DialogGraph graph;

    public GroupNode(Common common, String title, DialogGraph graph) {
        super(common);
        this.title = title;
        this.graph = graph;
    }

    public String title() { return title; }
    public DialogGraph graph() { return graph; }

    /** The group's input pins, top to bottom (external port order). */
    public List<InputPinNode> inputPins() {
        return graph.nodes().values().stream().filter(n -> n instanceof InputPinNode).map(n -> (InputPinNode) n)
                .sorted(Comparator.comparingDouble((GraphNode n) -> n.pos().y()).thenComparingDouble(n -> n.pos().x())).toList();
    }

    /** The group's output pins, top to bottom (external port order). */
    public List<OutputPinNode> outputPins() {
        return graph.nodes().values().stream().filter(n -> n instanceof OutputPinNode).map(n -> (OutputPinNode) n)
                .sorted(Comparator.comparingDouble((GraphNode n) -> n.pos().y()).thenComparingDouble(n -> n.pos().x())).toList();
    }

    /** External ports derived from the pins inside; one port per pin, named after the pin's id. */
    @Override
    public List<PortDef> ports() {
        List<PortDef> out = new ArrayList<>();
        for (InputPinNode p : inputPins()) {
            out.add(p.kind() == PortDef.Kind.FLOW ? PortDef.flowIn(p.id()) : PortDef.boolIn(p.id(), false));
        }
        for (OutputPinNode p : outputPins()) {
            out.add(p.kind() == PortDef.Kind.FLOW ? PortDef.flowOut(p.id()) : PortDef.boolOut(p.id()));
        }
        return out;
    }

    /** The topmost flow input pin: where entry edges and port-less arrivals enter the group. */
    public Optional<InputPinNode> firstFlowInput() {
        return inputPins().stream().filter(p -> p.kind() == PortDef.Kind.FLOW).findFirst();
    }

    @Override
    public NodeType<?> type() { return NodeTypes.GROUP; }

    @Override
    public GroupNode withPos(NodePos pos) {
        return new GroupNode(common.withPos(pos), title, graph);
    }

    public GroupNode withGraph(DialogGraph graph) {
        return new GroupNode(common, title, graph);
    }

    @Override
    public GroupNode withId(String id) {
        return new GroupNode(common.withId(id), title, graph);
    }

    /**
     * Upgrade a pre-pin sub-graph (entries marked where flow enters; flow returned when a node's {@code next}
     * was unconnected) to explicit pins named {@code in} / {@code next}, so old outer edges to the group's old
     * {@code in} and {@code next} ports keep working.
     */
    private static DialogGraph migrate(DialogGraph g) {
        if (g.nodes().isEmpty()) return g;
        boolean hasPins = g.nodes().values().stream().anyMatch(n -> n instanceof InputPinNode || n instanceof OutputPinNode);
        if (hasPins) return g;
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, sumY = 0;
        for (GraphNode n : g.nodes().values()) { minX = Math.min(minX, n.pos().x()); maxX = Math.max(maxX, n.pos().x()); sumY += n.pos().y(); }
        float avgY = sumY / g.nodes().size();
        String inId = freeId(g, "in"), outId = freeId(g, "next");
        List<GraphNode> nodes = new ArrayList<>(g.nodes().values());
        nodes.add(new InputPinNode(Common.of(inId, minX - 150, avgY)));
        nodes.add(new OutputPinNode(Common.of(outId, maxX + 200, avgY)));
        List<Edge> edges = new ArrayList<>(g.edges());
        for (EntryEdge e : g.entries()) {
            if (g.node(e.target()) != null) edges.add(Edge.of(inId, PortDef.OUT, e.target(), PortDef.IN));
        }
        for (GraphNode n : g.nodes().values()) {
            if (n instanceof OptionNode) continue;
            if (n.port(PortDef.NEXT, PortDef.Direction.OUT).isPresent() && g.outgoing(n.id(), PortDef.NEXT).isEmpty()) {
                edges.add(Edge.of(n.id(), PortDef.NEXT, outId, PortDef.IN));
            }
        }
        return new DialogGraph(g.title(), g.comment(), nodes, edges, List.of());
    }

    private static String freeId(DialogGraph g, String base) {
        String id = base;
        for (int i = 2; g.node(id) != null; i++) id = base + "_" + i;
        return id;
    }
}
