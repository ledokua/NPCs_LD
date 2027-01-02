package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.Edge;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.PortDef;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The graph being edited plus undo/redo. {@link DialogGraph} is immutable, so every edit swaps the whole
 * value; undo is a stack of previous values. Listeners are told after each change so views can rebuild.
 * <p>
 * Groups: {@link #path()} is the chain of group ids currently opened; {@link #graph()} is the sub-graph at that
 * level and edits to it are written back into the {@link #root()} graph.
 */
public final class EditorModel {
    private ResourceLocation id;
    private DialogGraph root;
    private final List<String> path = new ArrayList<>();
    private final Deque<DialogGraph> undo = new ArrayDeque<>();
    private final Deque<DialogGraph> redo = new ArrayDeque<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private boolean dirty;
    private int counter;

    public EditorModel(ResourceLocation id, DialogGraph graph) {
        this.id = id;
        this.root = graph;
    }

    public ResourceLocation id() { return id; }
    public void id(ResourceLocation id) { this.id = id; notifyListeners(); }
    /** The whole dialog (what gets saved). */
    public DialogGraph root() { return root; }
    /** The graph at the current group level. */
    public DialogGraph graph() { return graphAt(root, path); }
    public List<String> path() { return List.copyOf(path); }
    /** Validator-style path string ("" at root, "a/b" inside groups). */
    public String pathString() { return String.join("/", path); }

    private static DialogGraph graphAt(DialogGraph g, List<String> path) {
        for (String id : path) {
            if (g.node(id) instanceof GroupNode grp) g = grp.graph(); else break;
        }
        return g;
    }

    /** Write {@code sub} into {@code base} at {@code path}. */
    private static DialogGraph replaceAt(DialogGraph base, List<String> path, int depth, DialogGraph sub) {
        if (depth == path.size()) return sub;
        if (!(base.node(path.get(depth)) instanceof GroupNode grp)) return base;
        return base.withNode(grp.withGraph(replaceAt(grp.graph(), path, depth + 1, sub)));
    }

    /** Titles along the path (root excluded), for breadcrumbs. */
    public List<String> pathTitles() {
        List<String> out = new ArrayList<>();
        DialogGraph g = root;
        for (String id : path) {
            if (g.node(id) instanceof GroupNode grp) { out.add(grp.title()); g = grp.graph(); } else out.add(id);
        }
        return out;
    }

    /** Open a group node at the current level. */
    public void enter(String groupId) {
        if (!(graph().node(groupId) instanceof GroupNode)) return;
        path.add(groupId);
        lastCoalesceKey = null;
        notifyListeners();
    }

    /** Go up to depth {@code depth} (0 = root). */
    public void exitTo(int depth) {
        if (depth < 0 || depth >= path.size()) return;
        while (path.size() > depth) path.remove(path.size() - 1);
        lastCoalesceKey = null;
        notifyListeners();
    }

    private void fixPath() {
        DialogGraph g = root;
        for (int i = 0; i < path.size(); i++) {
            if (g.node(path.get(i)) instanceof GroupNode grp) g = grp.graph();
            else { while (path.size() > i) path.remove(path.size() - 1); break; }
        }
    }
    public boolean isDirty() { return dirty; }
    /** {@code sent} is saved; an edit made while it was on its way is not. */
    public void markSaved(DialogGraph sent) {
        if (root == sent) dirty = false;
        notifyListeners();
    }
    public void onChange(Runnable r) { listeners.add(r); }

    /** Apply an edit (undoable). */
    public void edit(DialogGraph next) { edit(next, null); }

    /**
     * Apply an edit; consecutive edits sharing the same non-null {@code coalesceKey} (e.g. keystrokes in one text
     * field) form a single undo step. Any other edit, undo/redo or {@link #breakCoalescing()} ends the run.
     */
    public void edit(DialogGraph next, @Nullable Object coalesceKey) {
        if (next == graph()) return;
        next = pruneRandomOutputs(next);
        boolean merge = coalesceKey != null && coalesceKey.equals(lastCoalesceKey) && liveFrom == null;
        if (!merge) pushUndo();
        lastCoalesceKey = coalesceKey;
        redo.clear();
        root = replaceAt(root, path, 0, next);
        fixPath();
        dirty = true;
        notifyListeners();
    }

    /** Expandable nodes: drop trailing slots that lost their wires (middle gaps are kept). */
    private static DialogGraph pruneRandomOutputs(DialogGraph g) {
        for (GraphNode n : List.copyOf(g.nodes().values())) {
            if (!(n instanceof net.ledok.npcsld.dialog.node.ExpandableNode ex)) continue;
            int slots = ex.slots();
            while (slots > 1 && wiresOn(g, n.id(), ex, slots - 1) == 0) slots--;
            if (slots != ex.slots()) g = g.withNode(ex.withSlots(slots));
        }
        return g;
    }

    private static int wiresOn(DialogGraph g, String nodeId, net.ledok.npcsld.dialog.node.ExpandableNode ex, int slot) {
        String port = ex.slotPort(slot);
        return ex.slotDirection() == net.ledok.npcsld.dialog.PortDef.Direction.OUT
                ? g.outgoing(nodeId, port).size() : g.incoming(nodeId, port).size();
    }

    /** Replace the whole dialog (all levels) as one undo step; used by group/ungroup. */
    public void editRoot(DialogGraph nextRoot) {
        if (nextRoot == root) return;
        pushUndo();
        lastCoalesceKey = null;
        redo.clear();
        root = nextRoot;
        fixPath();
        dirty = true;
        notifyListeners();
    }

    private @Nullable Object lastCoalesceKey;
    /** The dialog before the live changes of a drag that isn't committed yet: undo goes back to this. */
    private @Nullable DialogGraph liveFrom;

    private void pushUndo() {
        undo.push(liveFrom != null ? liveFrom : root);
        liveFrom = null;
        if (undo.size() > 100) undo.removeLast();
    }

    private void live(DialogGraph next) {
        if (liveFrom == null) liveFrom = root;
        root = replaceAt(root, path, 0, next);
    }

    /** The next coalescable edit starts a new undo step (call when a text field loses focus). */
    public void breakCoalescing() { lastCoalesceKey = null; }

    /** Position changes coalesce: a drag is one undo step (caller pushes once via {@link #edit} at drag end). */
    public void setPositionLive(String nodeId, NodePos pos) {
        GraphNode n = graph().node(nodeId);
        if (n != null) live(graph().withNode(n.withPos(pos)));
    }

    /** Live waypoint drag: replace the edge without an undo entry (commit with {@link #edit} at the end). */
    public void setEdgeLive(Edge edge) {
        live(graph().withEdge(edge));
    }

    public void undo() {
        lastCoalesceKey = null;
        if (undo.isEmpty()) return;
        liveFrom = null;
        redo.push(root);
        root = undo.pop();
        fixPath();
        dirty = true;
        notifyListeners();
    }

    public void redo() {
        lastCoalesceKey = null;
        if (redo.isEmpty()) return;
        liveFrom = null;
        undo.push(root);
        root = redo.pop();
        fixPath();
        dirty = true;
        notifyListeners();
    }

    public boolean canUndo() { return !undo.isEmpty(); }
    public boolean canRedo() { return !redo.isEmpty(); }

    public String freshId(String prefix) {
        String candidate;
        do { candidate = prefix + "_" + (++counter); } while (graph().node(candidate) != null);
        return candidate;
    }

    // ---------------------------------------------------------------- clipboard

    // Static on purpose: each dialog gets its own EditorModel, and the point of the clipboard is
    // carrying nodes from one dialog into another. Everything in it is immutable, so sharing is safe.
    private static List<GraphNode> clipNodes = List.of();
    private static List<Edge> clipEdges = List.of();

    /** Copy nodes (and the edges among them). An empty selection keeps the old clipboard. */
    public void copy(java.util.Collection<String> ids) {
        DialogGraph graph = graph();
        List<GraphNode> nodes = ids.stream().map(graph::node).filter(java.util.Objects::nonNull).toList();
        if (nodes.isEmpty()) return;
        clipNodes = nodes;
        clipEdges = graph.edges().stream().filter(e -> ids.contains(e.fromNode()) && ids.contains(e.toNode())).toList();
    }

    public boolean hasClipboard() { return !clipNodes.isEmpty(); }

    /**
     * Paste as new nodes, offset from where they were copied. An id is kept when it is free here (a
     * hand-picked id survives the trip into another dialog) and freshened on a clash; the edges among
     * the copied nodes come along. Pins are dropped when pasting at root — they only mean something
     * inside a group, where a pasted pin becomes a new port. Returns the new ids.
     */
    public List<String> paste(float dx, float dy) {
        List<GraphNode> nodes = path.isEmpty() ? clipNodes.stream().filter(n -> !isPin(n)).toList() : clipNodes;
        if (nodes.isEmpty()) return List.of();
        java.util.Map<String, String> remap = new java.util.HashMap<>();
        DialogGraph g = graph();
        List<String> created = new ArrayList<>();
        for (GraphNode n : nodes) {
            String id = g.node(n.id()) == null ? n.id() : freshIdIn(g, n.id().replaceAll("_\\d+$", ""));
            remap.put(n.id(), id);
            GraphNode copy = n.withId(id).withPos(new NodePos(n.pos().x() + dx, n.pos().y() + dy));
            g = g.withNode(copy);
            created.add(id);
        }
        for (Edge e : clipEdges) {
            String from = remap.get(e.fromNode()), to = remap.get(e.toNode());
            if (from == null || to == null) continue; // touched a pin dropped at root
            g = g.withEdge(new Edge(from, e.fromPort(), to, e.toPort(),
                    e.points().stream().map(pt -> new NodePos(pt.x() + dx, pt.y() + dy)).toList()));
        }
        edit(g);
        return created;
    }

    /** Paste with the copied selection's centre at a world point (its internal layout is kept). */
    public List<String> pasteAt(float x, float y) {
        if (clipNodes.isEmpty()) return List.of();
        float cx = 0, cy = 0;
        for (GraphNode n : clipNodes) { cx += n.pos().x(); cy += n.pos().y(); }
        return paste(x - cx / clipNodes.size(), y - cy / clipNodes.size());
    }

    /**
     * Put a whole piece of dialog in, centred on a world point; at the root its entries start conversations here too, and
     * the line of an NPC with nothing to say goes, or it would be said in place of the piece's own.
     */
    public List<String> insert(DialogGraph piece, float x, float y) {
        List<GraphNode> heldNodes = clipNodes;
        List<Edge> heldEdges = clipEdges;
        try {
            clipNodes = new ArrayList<>(piece.nodes().values());
            clipEdges = piece.edges();
            List<String> created = pasteAt(x, y);
            if (path.isEmpty() && !created.isEmpty()) {
                DialogGraph g = graph();
                for (var entry : piece.entries()) {
                    int i = new ArrayList<>(piece.nodes().keySet()).indexOf(entry.target());
                    if (i >= 0 && i < created.size()) g = g.withEntry(created.get(i));
                }
                if (!piece.entries().isEmpty()) g = PlaceholderLine.dropFrom(g);
                edit(g);
            }
            return created;
        } finally {
            clipNodes = heldNodes;
            clipEdges = heldEdges;
        }
    }

    private static boolean isPin(GraphNode n) {
        return n instanceof net.ledok.npcsld.dialog.node.InputPinNode
                || n instanceof net.ledok.npcsld.dialog.node.OutputPinNode;
    }

    private String freshIdIn(DialogGraph g, String prefix) {
        String candidate;
        do { candidate = prefix + "_" + (++counter); } while (g.node(candidate) != null || graph().node(candidate) != null);
        return candidate;
    }

    /**
     * Rename a node, remapping edges and entry edges. A pin rename also renames the matching port on the
     * enclosing group node, so the parent level's wires follow. Returns false if the id is taken or invalid.
     */
    public boolean renameNode(String oldId, String newId) {
        DialogGraph graph = graph();
        if (newId.isBlank() || newId.equals(oldId) || graph.node(newId) != null) return false;
        GraphNode n = graph.node(oldId);
        if (n == null) return false;
        List<GraphNode> nodes = new ArrayList<>();
        for (GraphNode g : graph.nodes().values()) nodes.add(g.id().equals(oldId) ? n.withId(newId) : g);
        List<Edge> edges = graph.edges().stream().map(e -> new Edge(
                e.fromNode().equals(oldId) ? newId : e.fromNode(), e.fromPort(),
                e.toNode().equals(oldId) ? newId : e.toNode(), e.toPort(), e.points())).toList();
        List<net.ledok.npcsld.dialog.EntryEdge> entries = graph.entries().stream().map(en -> en.target().equals(oldId)
                ? new net.ledok.npcsld.dialog.EntryEdge(newId, en.comment()) : en).toList();
        DialogGraph renamed = new DialogGraph(graph.title(), graph.comment(), nodes, edges, entries);
        boolean pin = n instanceof net.ledok.npcsld.dialog.node.InputPinNode || n instanceof net.ledok.npcsld.dialog.node.OutputPinNode;
        if (!pin || path.isEmpty()) {
            edit(renamed);
            return true;
        }
        // The pin's id is the group's port name: patch the parent level's wires into/out of that port too.
        List<String> parentPath = new ArrayList<>(path.subList(0, path.size() - 1));
        String groupId = path.get(path.size() - 1);
        DialogGraph newRoot = replaceAt(root, path, 0, renamed);
        DialogGraph parent = graphAt(newRoot, parentPath);
        List<Edge> parentEdges = parent.edges().stream().map(e -> new Edge(
                e.fromNode(), e.fromNode().equals(groupId) && e.fromPort().equals(oldId) ? newId : e.fromPort(),
                e.toNode(), e.toNode().equals(groupId) && e.toPort().equals(oldId) ? newId : e.toPort(), e.points())).toList();
        DialogGraph newParent = new DialogGraph(parent.title(), parent.comment(),
                new ArrayList<>(parent.nodes().values()), parentEdges, parent.entries());
        editRoot(replaceAt(newRoot, parentPath, 0, newParent));
        return true;
    }

    /** Replace a node's content keeping its id and position. */
    public void replaceNode(GraphNode node) { edit(graph().withNode(node)); }

    public void addNode(GraphNode node) { edit(graph().withNode(node)); }
    public void removeNode(String id) { edit(graph().withoutNode(id)); }
    public void addEdge(Edge edge) { edit(graph().withEdge(edge)); }
    public void removeEdge(Edge edge) { edit(graph().withoutEdge(edge)); }

    // ---------------------------------------------------------------- grouping

    /**
     * Collapse nodes at the current level into a new group. Every wire crossing the selection boundary gets an
     * input / output pin inside the group (the pin's id becomes the group's port), so all connections survive.
     * Boolean wires cannot cross a group boundary and are dropped. Returns the group id, or null.
     */
    public @Nullable String groupNodes(java.util.Collection<String> ids, String title) {
        DialogGraph g = graph();
        // Options group along with everything else (group a dialog together with its options and the
        // 'options' wires stay internal); only pins are excluded — they belong to the enclosing boundary.
        List<GraphNode> inner = ids.stream().map(g::node).filter(java.util.Objects::nonNull)
                .filter(n -> !(n instanceof net.ledok.npcsld.dialog.node.InputPinNode)
                        && !(n instanceof net.ledok.npcsld.dialog.node.OutputPinNode)).toList();
        if (inner.isEmpty()) return null;
        Set<String> in = inner.stream().map(GraphNode::id).collect(java.util.stream.Collectors.toSet());
        float cx = 0, cy = 0;
        for (GraphNode n : inner) { cx += n.pos().x(); cy += n.pos().y(); }
        cx /= inner.size(); cy /= inner.size();
        String groupId = freshId("group");

        // Recentre the selection inside the group and remember its bounds for pin placement.
        List<GraphNode> innerNodes = new ArrayList<>();
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        for (GraphNode n : inner) {
            NodePos p = new NodePos(n.pos().x() - cx + 260, n.pos().y() - cy + 140);
            innerNodes.add(n.withPos(p));
            minX = Math.min(minX, p.x());
            maxX = Math.max(maxX, p.x());
        }

        List<Edge> innerEdges = new ArrayList<>(), outerEdges = new ArrayList<>();
        Set<String> usedIds = new java.util.HashSet<>(in);
        // One pin per inner (node, port) a boundary wire touches; creation order stacks them top to bottom.
        Map<String, String> inPins = new LinkedHashMap<>(), outPins = new LinkedHashMap<>();
        List<GraphNode> pins = new ArrayList<>();
        float pinInX = minX - 150, pinOutX = maxX + 200;

        for (Edge e : g.edges()) {
            boolean f = in.contains(e.fromNode()), t = in.contains(e.toNode());
            if (f && t) { innerEdges.add(e); continue; }
            if (!f && !t) { outerEdges.add(e); continue; }
            GraphNode src = g.node(e.fromNode());
            PortDef.Kind kind = src != null && src.port(e.fromPort(), PortDef.Direction.OUT)
                    .map(p -> p.kind() == PortDef.Kind.BOOL).orElse(false) ? PortDef.Kind.BOOL : PortDef.Kind.FLOW;
            if (t) {
                String pin = inPins.computeIfAbsent(e.toNode() + "." + e.toPort(), k -> {
                    String id = pinId(usedIds, "in", inPins.size());
                    pins.add(new net.ledok.npcsld.dialog.node.InputPinNode(GraphNode.Common.of(id, pinInX, 60 + inPins.size() * 60), kind));
                    innerEdges.add(Edge.of(id, PortDef.OUT, e.toNode(), e.toPort()));
                    return id;
                });
                outerEdges.add(new Edge(e.fromNode(), e.fromPort(), groupId, pin, List.of()));
            } else {
                String pin = outPins.computeIfAbsent(e.fromNode() + "." + e.fromPort(), k -> {
                    String id = pinId(usedIds, "out", outPins.size());
                    pins.add(new net.ledok.npcsld.dialog.node.OutputPinNode(GraphNode.Common.of(id, pinOutX, 60 + outPins.size() * 60), kind));
                    innerEdges.add(Edge.of(e.fromNode(), e.fromPort(), id, PortDef.IN));
                    return id;
                });
                outerEdges.add(new Edge(groupId, pin, e.toNode(), e.toPort(), List.of()));
            }
        }
        // Entries pointing inside: an input pin wired to them, and the outer entry moves to the group.
        List<net.ledok.npcsld.dialog.EntryEdge> outerEntries = new ArrayList<>();
        boolean groupIsEntry = false;
        for (net.ledok.npcsld.dialog.EntryEdge en : g.entries()) {
            if (!in.contains(en.target())) { outerEntries.add(en); continue; }
            groupIsEntry = true;
            inPins.computeIfAbsent(en.target() + "." + PortDef.IN, k -> {
                String id = pinId(usedIds, "in", inPins.size());
                pins.add(new net.ledok.npcsld.dialog.node.InputPinNode(GraphNode.Common.of(id, pinInX, 60 + inPins.size() * 60)));
                innerEdges.add(Edge.of(id, PortDef.OUT, en.target(), PortDef.IN));
                return id;
            });
        }
        if (groupIsEntry) outerEntries.add(net.ledok.npcsld.dialog.EntryEdge.always(groupId));
        // A group is always wireable: give it at least one pin of each kind.
        if (inPins.isEmpty()) {
            String id = pinId(usedIds, "in", 0);
            pins.add(new net.ledok.npcsld.dialog.node.InputPinNode(GraphNode.Common.of(id, pinInX, 60)));
            // Wire the pin to something sensible: options only accept wires from dialogs/branches, skip them.
            GraphNode first = inner.stream()
                    .filter(n -> !(n instanceof net.ledok.npcsld.dialog.node.OptionNode)).findFirst().orElse(null);
            String inPort = first == null ? null : first.ports().stream()
                    .filter(p -> p.dir() == PortDef.Direction.IN && p.kind() == PortDef.Kind.FLOW)
                    .map(PortDef::name).findFirst().orElse(null);
            if (first != null && inPort != null) innerEdges.add(Edge.of(id, PortDef.OUT, first.id(), inPort));
        }
        if (outPins.isEmpty()) pins.add(new net.ledok.npcsld.dialog.node.OutputPinNode(GraphNode.Common.of(pinId(usedIds, "out", 0), pinOutX, 60)));

        innerNodes.addAll(pins);
        DialogGraph sub = new DialogGraph(java.util.Optional.empty(), java.util.Optional.empty(), innerNodes, innerEdges, List.of());
        GroupNode group = new GroupNode(GraphNode.Common.of(groupId).withPos(new NodePos(Math.round(cx), Math.round(cy))), title, sub);
        List<GraphNode> outerNodes = new ArrayList<>();
        for (GraphNode n : g.nodes().values()) if (!in.contains(n.id())) outerNodes.add(n);
        outerNodes.add(group);
        edit(new DialogGraph(g.title(), g.comment(), outerNodes, outerEdges, outerEntries));
        return groupId;
    }

    /**
     * Apply an edit that removed pins from the current group level: the parent level's wires into/out of the
     * matching group ports are dropped in the same undo step.
     */
    public void editRemovingPins(DialogGraph next, java.util.Collection<String> removedPinIds) {
        if (path.isEmpty() || removedPinIds.isEmpty()) { edit(next); return; }
        List<String> parentPath = new ArrayList<>(path.subList(0, path.size() - 1));
        String groupId = path.get(path.size() - 1);
        DialogGraph newRoot = replaceAt(root, path, 0, next);
        DialogGraph parent = graphAt(newRoot, parentPath);
        List<Edge> parentEdges = parent.edges().stream().filter(e ->
                !(e.fromNode().equals(groupId) && removedPinIds.contains(e.fromPort()))
                        && !(e.toNode().equals(groupId) && removedPinIds.contains(e.toPort()))).toList();
        DialogGraph newParent = new DialogGraph(parent.title(), parent.comment(),
                new ArrayList<>(parent.nodes().values()), parentEdges, parent.entries());
        editRoot(replaceAt(newRoot, parentPath, 0, newParent));
    }

    /** "in", "in_2", "in_3"… avoiding {@code used}; the picked id is added to {@code used}. */
    private static String pinId(Set<String> used, String base, int index) {
        String id = index == 0 ? base : base + "_" + (index + 1);
        for (int i = index + 2; !used.add(id); i++) id = base + "_" + i;
        return id;
    }

    /**
     * Inline a group's nodes at the current level (ids are freshened on clashes). The group's pins dissolve:
     * outer wires into a port reconnect to whatever that input pin fed, outer wires out of a port reconnect
     * from whatever fed that output pin. Returns the new ids.
     */
    public List<String> ungroup(String groupId) {
        DialogGraph g = graph();
        if (!(g.node(groupId) instanceof GroupNode grp)) return List.of();
        DialogGraph sub = grp.graph();
        java.util.Map<String, String> remap = new java.util.HashMap<>();
        List<GraphNode> nodes = new ArrayList<>();
        for (GraphNode n : g.nodes().values()) if (!n.id().equals(groupId)) nodes.add(n);
        float ox = grp.pos().x() - 260, oy = grp.pos().y() - 140;
        DialogGraph probe = g;
        for (GraphNode n : sub.nodes().values()) {
            if (n instanceof net.ledok.npcsld.dialog.node.InputPinNode || n instanceof net.ledok.npcsld.dialog.node.OutputPinNode) continue;
            String id = probe.node(n.id()) == null && !n.id().equals(groupId) ? n.id() : freshIdIn(probe, n.id().replaceAll("_\\d+$", ""));
            remap.put(n.id(), id);
            GraphNode moved = n.withId(id).withPos(new NodePos(n.pos().x() + ox, n.pos().y() + oy));
            nodes.add(moved);
            probe = probe.withNode(moved);
        }
        List<Edge> edges = new ArrayList<>();
        for (Edge e : g.edges()) {
            if (e.toNode().equals(groupId)) { // outer → group.<pin>: reconnect to the pin's inner targets
                if (sub.node(e.toPort()) instanceof net.ledok.npcsld.dialog.node.InputPinNode pin) {
                    for (Edge inner : sub.outgoing(pin.id(), PortDef.OUT)) {
                        String t = remap.get(inner.toNode());
                        if (t != null) edges.add(new Edge(e.fromNode(), e.fromPort(), t, inner.toPort(), List.of()));
                    }
                }
            } else if (e.fromNode().equals(groupId)) { // group.<pin> → outer: reconnect from the pin's inner sources
                if (sub.node(e.fromPort()) instanceof net.ledok.npcsld.dialog.node.OutputPinNode pin) {
                    for (Edge inner : sub.incoming(pin.id(), PortDef.IN)) {
                        String s = remap.get(inner.fromNode());
                        if (s != null) edges.add(new Edge(s, inner.fromPort(), e.toNode(), e.toPort(), List.of()));
                    }
                }
            } else edges.add(e);
        }
        for (Edge e : sub.edges()) {
            String from = remap.get(e.fromNode()), to = remap.get(e.toNode());
            if (from == null || to == null) continue; // touched a pin: handled above
            edges.add(new Edge(from, e.fromPort(), to, e.toPort(),
                    e.points().stream().map(p -> new NodePos(p.x() + ox, p.y() + oy)).toList()));
        }
        // Entries to the group enter through its topmost input pin; move them to that pin's targets.
        List<net.ledok.npcsld.dialog.EntryEdge> entries = new ArrayList<>();
        for (net.ledok.npcsld.dialog.EntryEdge en : g.entries()) {
            if (!en.target().equals(groupId)) { entries.add(en); continue; }
            grp.inputPins().stream().findFirst().ifPresent(pin -> {
                for (Edge inner : sub.outgoing(pin.id(), PortDef.OUT)) {
                    String t = remap.get(inner.toNode());
                    if (t != null) entries.add(net.ledok.npcsld.dialog.EntryEdge.always(t));
                }
            });
        }
        edit(new DialogGraph(g.title(), g.comment(), nodes, edges, entries));
        return new ArrayList<>(remap.values());
    }

    private void notifyListeners() {
        for (Runnable r : List.copyOf(listeners)) r.run();
    }
}
