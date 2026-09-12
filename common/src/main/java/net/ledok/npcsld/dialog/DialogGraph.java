package net.ledok.npcsld.dialog;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.node.GraphNode;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * A complete conversation graph: nodes, edges between ports, and prioritized entry edges.
 * Immutable value object with a Codec; the file name in the datapack is its id.
 */
public final class DialogGraph {
    public static final Codec<DialogGraph> CODEC = Codec.lazyInitialized(() -> RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.optionalFieldOf("title").forGetter(g -> g.title),
            Codec.STRING.optionalFieldOf("comment").forGetter(g -> g.comment),
            NODES_CODEC.fieldOf("nodes").forGetter(g -> List.copyOf(g.nodes.values())),
            Edge.CODEC.listOf().optionalFieldOf("edges", List.of()).forGetter(g -> g.edges),
            EntryEdge.CODEC.listOf().optionalFieldOf("entries", List.of()).forGetter(g -> g.entries)
    ).apply(i, DialogGraph::new)));

    /** Node ids must be unique: a duplicate is a codec error rather than a silent overwrite. */
    private static final Codec<List<GraphNode>> NODES_CODEC = GraphNode.CODEC.listOf().validate(list -> {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (GraphNode n : list) {
            if (!seen.add(n.id())) return com.mojang.serialization.DataResult.error(() -> "duplicate node id '" + n.id() + "'");
        }
        return com.mojang.serialization.DataResult.success(list);
    });

    private final Optional<String> title;
    private final Optional<String> comment;
    private final Map<String, GraphNode> nodes;
    private final List<Edge> edges;
    private final List<EntryEdge> entries;

    public DialogGraph(Optional<String> title, List<GraphNode> nodes, List<Edge> edges, List<EntryEdge> entries) {
        this(title, Optional.empty(), nodes, edges, entries);
    }

    public DialogGraph(Optional<String> title, Optional<String> comment, List<GraphNode> nodes, List<Edge> edges, List<EntryEdge> entries) {
        this.title = title;
        this.comment = comment;
        Map<String, GraphNode> map = new LinkedHashMap<>();
        for (GraphNode n : nodes) map.put(n.id(), n); // duplicates are rejected by the codec; last wins for programmatic callers
        this.nodes = Collections.unmodifiableMap(map);
        this.edges = List.copyOf(edges);
        List<EntryEdge> unique = new ArrayList<>();
        for (EntryEdge e : entries) if (unique.stream().noneMatch(u -> u.target().equals(e.target()))) unique.add(e);
        this.entries = Collections.unmodifiableList(unique);
    }

    public static Builder builder() {
        return new Builder();
    }

    public Optional<String> title() { return title; }
    public Optional<String> comment() { return comment; }
    public Map<String, GraphNode> nodes() { return nodes; }
    public List<Edge> edges() { return edges; }
    /** Entry edges (one per target, authoring order). */
    public List<EntryEdge> entries() { return entries; }

    public boolean hasEntry(String target) { return entries.stream().anyMatch(e -> e.target().equals(target)); }

    public DialogGraph withEntry(String target) {
        if (hasEntry(target)) return this;
        List<EntryEdge> l = new ArrayList<>(entries);
        l.add(EntryEdge.always(target));
        return withEntries(l);
    }

    public DialogGraph withoutEntry(String target) {
        return withEntries(entries.stream().filter(e -> !e.target().equals(target)).toList());
    }

    public @Nullable GraphNode node(String id) { return nodes.get(id); }

    /** Edges leaving {@code (node, port)}, in declaration order. */
    public List<Edge> outgoing(String nodeId, String port) {
        return edges.stream().filter(e -> e.fromNode().equals(nodeId) && e.fromPort().equals(port)).toList();
    }

    public List<Edge> outgoing(String nodeId) {
        return edges.stream().filter(e -> e.fromNode().equals(nodeId)).toList();
    }

    public List<Edge> incoming(String nodeId, String port) {
        return edges.stream().filter(e -> e.toNode().equals(nodeId) && e.toPort().equals(port)).toList();
    }

    public List<Edge> incoming(String nodeId) {
        return edges.stream().filter(e -> e.toNode().equals(nodeId)).toList();
    }

    /** The single target of a non-multi flow port, if connected. */
    public Optional<String> next(String nodeId, String port) {
        return outgoing(nodeId, port).stream().map(Edge::toNode).findFirst();
    }

    // ---------------------------------------------------------------- mutation (returns new graphs)

    public DialogGraph withNode(GraphNode node) {
        List<GraphNode> list = nodes.values().stream().filter(n -> !n.id().equals(node.id())).collect(Collectors.toCollection(ArrayList::new));
        list.add(node);
        return new DialogGraph(title, comment, list, edges, entries);
    }

    public DialogGraph withoutNode(String id) {
        List<GraphNode> list = nodes.values().stream().filter(n -> !n.id().equals(id)).toList();
        List<Edge> es = edges.stream().filter(e -> !e.fromNode().equals(id) && !e.toNode().equals(id)).toList();
        List<EntryEdge> en = entries.stream().filter(e -> !e.target().equals(id)).toList();
        return new DialogGraph(title, comment, list, es, en);
    }

    /** Add or replace (same endpoints) an edge. */
    public DialogGraph withEdge(Edge edge) {
        if (edges.contains(edge)) return this;
        List<Edge> es = new ArrayList<>();
        boolean replaced = false;
        for (Edge e : edges) {
            if (e.sameEndpoints(edge)) { es.add(edge); replaced = true; } else es.add(e);
        }
        if (!replaced) es.add(edge);
        return new DialogGraph(title, comment, List.copyOf(nodes.values()), es, entries);
    }

    /** Remove the edge with these endpoints (waypoints ignored). */
    public DialogGraph withoutEdge(Edge edge) {
        return new DialogGraph(title, comment, List.copyOf(nodes.values()), edges.stream().filter(e -> !e.sameEndpoints(edge)).toList(), entries);
    }

    public Optional<Edge> findEdge(Edge like) {
        return edges.stream().filter(e -> e.sameEndpoints(like)).findFirst();
    }

    public DialogGraph withEntries(List<EntryEdge> entries) {
        return new DialogGraph(title, comment, List.copyOf(nodes.values()), edges, entries);
    }

    public DialogGraph withTitle(@Nullable String title) {
        return new DialogGraph(Optional.ofNullable(title), comment, List.copyOf(nodes.values()), edges, entries);
    }

    public static final class Builder {
        private String title;
        private final List<GraphNode> nodes = new ArrayList<>();
        private final List<Edge> edges = new ArrayList<>();
        private final List<EntryEdge> entries = new ArrayList<>();

        public Builder title(String title) { this.title = title; return this; }
        public Builder node(GraphNode node) { nodes.add(node); return this; }
        public Builder edge(Edge edge) { edges.add(edge); return this; }
        public Builder flow(String from, String to) { return edge(Edge.flow(from, to)); }
        public Builder edge(String from, String fromPort, String to, String toPort) { return edge(Edge.of(from, fromPort, to, toPort)); }
        public Builder entry(EntryEdge entry) { entries.add(entry); return this; }
        public Builder entry(String target) { return entry(EntryEdge.always(target)); }

        public DialogGraph build() {
            return new DialogGraph(Optional.ofNullable(title), nodes, edges, entries);
        }
    }
}
