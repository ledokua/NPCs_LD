package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.Edge;
import net.ledok.npcsld.dialog.EntryEdge;
import net.ledok.npcsld.dialog.GraphRules;
import net.ledok.npcsld.dialog.GraphValidator;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.node.NodeType;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.CanvasNode;
import net.ledok.vectorlib.client.canvas.CanvasRenderContext;
import net.ledok.vectorlib.client.canvas.Interactive;
import net.ledok.vectorlib.client.canvas.Path2D;
import net.ledok.vectorlib.client.canvas.Rect;
import net.ledok.vectorlib.client.canvas.ShapeNode;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.Tessellator;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.ContextMenu;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pannable, zoomable canvas showing an {@link EditorModel}'s graph: node widgets, bezier wires, wire dragging,
 * selection and context menus. The {@code world} group carries pan/zoom; everything else is in world units.
 */
public final class GraphView extends CanvasGroup implements Interactive {
    private static final float MIN_ZOOM = 0.25f, MAX_ZOOM = 3f;

    private final EditorModel model;
    private float viewWidth, viewHeight;
    private final CanvasGroup world = new CanvasGroup();
    private final WireLayer wires = new WireLayer();
    private final CanvasGroup nodes = new CanvasGroup();
    private final Map<String, NodeWidget> widgets = new LinkedHashMap<>();
    /** The entry box; null while inside a group (groups start at their input pins instead). */
    private @Nullable EntryWidget entry;
    /** Screen-fixed side rails shown inside a group: input pins left, output pins right. */
    private final CanvasGroup leftRail = new CanvasGroup(), rightRail = new CanvasGroup();
    private final Map<String, RailPinWidget> railPins = new LinkedHashMap<>();
    private @Nullable RailAddWidget addIn, addOut;
    private final Set<String> selection = new LinkedHashSet<>();
    /** Selected wire reroute points, keyed by {@link #wpKey}; they move and delete with the node selection. */
    private final Set<String> wpSelection = new LinkedHashSet<>();
    private final Map<String, WaypointWidget> waypoints = new LinkedHashMap<>();

    // Wire drag state (root-space endpoint while dragging / while the drop menu is open).
    private @Nullable PortWidget wireFrom;
    private float wireX, wireY;
    private @Nullable PortWidget wireTarget;
    /** The rail ⊕ under the pointer while a compatible wire is dragged (drop = create pin + connect). */
    private @Nullable RailAddWidget wireAddTarget;
    private boolean wireMenuOpen;
    /** Wire started with a click (not a drag): follows the pointer until the next click. */
    private boolean wireSticky;
    private boolean panning;
    // Rubber-band selection in view-local space.
    private boolean banding;
    private float bandX0, bandY0, bandX1, bandY1;
    private float entryX = -180, entryY = 20;
    private Map<String, List<GraphValidator.Problem>> problems = Map.of();
    private long lastClickAt;
    private float lastClickX, lastClickY;

    /** Grid offset accumulated from panning only (zooming about the cursor must not move the grid). */
    private float gridOx, gridOy;

    public GraphView(EditorModel model, float width, float height) {
        this.model = model;
        this.viewWidth = width;
        this.viewHeight = height;
        world.add(wires);
        world.add(nodes);
        add(world);
        add(leftRail);
        add(rightRail);
        world.transform.translate(40, 40);
        model.onChange(this::rebuild);
        rebuild();
    }

    public EditorModel model() { return model; }
    public Set<String> selection() { return selection; }

    private final List<Runnable> selectionListeners = new ArrayList<>();
    private @Nullable Runnable entryClickListener;
    private @Nullable java.util.function.Consumer<String> openNodeListener;
    public void onSelectionChanged(Runnable r) { selectionListeners.add(r); }
    public void onEntryClicked(Runnable r) { entryClickListener = r; }
    /** Fired when a node's editor should open (double-click, or the node menu's Open). */
    public void onOpenNode(java.util.function.Consumer<String> l) { openNodeListener = l; }
    private void fireSelection() { for (Runnable r : selectionListeners) r.run(); }
    void entryClicked() { if (entryClickListener != null) entryClickListener.run(); }

    /** Select a node (or pin) and open its editor panel. */
    public void openNode(String id) {
        selectIds(List.of(id));
        if (openNodeListener != null) openNodeListener.accept(id);
    }
    public void resize(float w, float h) { viewWidth = w; viewHeight = h; layoutRails(); }

    @Override public Rect bounds() { return new Rect(0, 0, viewWidth, viewHeight); }
    @Override public boolean hitTest(float x, float y) { return bounds().contains(x, y); }
    @Override protected boolean clipsChildrenForPicking() { return true; }

    // ---------------------------------------------------------------- build

    public void rebuild() {
        trackGroupCamera();
        if (entry != null) { entryX = entry.transform.x; entryY = entry.transform.y; }
        nodes.clear();
        widgets.clear();
        DialogGraph g = model.graph();
        Map<String, List<GraphValidator.Problem>> byNode = new LinkedHashMap<>();
        String here = model.pathString();
        for (GraphValidator.Problem pr : GraphValidator.validate(model.root())) {
            if (pr.nodeId() == null) continue;
            if (pr.path().equals(here)) byNode.computeIfAbsent(pr.nodeId(), k -> new ArrayList<>()).add(pr);
            else if (pr.path().startsWith(here.isEmpty() ? "" : here + "/")) {
                // A problem inside a group at this level: badge the group node with a summary.
                String rest = here.isEmpty() ? pr.path() : pr.path().substring(here.length() + 1);
                String groupId = rest.contains("/") ? rest.substring(0, rest.indexOf('/')) : rest;
                if (g.node(groupId) instanceof GroupNode) {
                    byNode.computeIfAbsent(groupId, k -> new ArrayList<>()).add(new GraphValidator.Problem(pr.severity(), groupId, here, "inside: " + pr.nodeId() + ": " + pr.message()));
                }
            }
        }
        problems = byNode;
        boolean inGroup = !model.path().isEmpty();
        for (GraphNode n : g.nodes().values()) {
            if (inGroup && isPin(n)) continue; // pins live on the side rails, not the canvas
            NodeWidget w = new NodeWidget(this, n, byNode.getOrDefault(n.id(), List.of()));
            w.selected(selection.contains(n.id()));
            widgets.put(n.id(), w);
            nodes.add(w);
        }
        if (!inGroup) {
            entry = new EntryWidget(this, g.entries().size(), entryX, entryY);
            nodes.add(entry);
        } else entry = null;
        waypoints.clear();
        for (Edge e : g.edges()) {
            for (int i = 0; i < e.points().size(); i++) {
                WaypointWidget wp = new WaypointWidget(this, e, i);
                wp.selected(wpSelection.contains(wpKey(e, i)));
                waypoints.put(wpKey(e, i), wp);
                nodes.add(0, wp);
            }
        }
        buildRails(g, inGroup);
        Set<String> keep = new LinkedHashSet<>(widgets.keySet());
        keep.addAll(railPins.keySet());
        selection.retainAll(keep);
        wpSelection.retainAll(waypoints.keySet());
    }

    /** Cameras of the levels above, saved on the way into a group (index = that level's depth). */
    private final List<float[]> savedCameras = new ArrayList<>();
    private int lastDepth;

    /**
     * Entering a group starts the view centered on the world origin — Ctrl+G recenters a group's content
     * around it, so that is where the nodes are — instead of inheriting whatever spot of the outer graph
     * was on screen. Going back restores the outer camera exactly as it was left, zoom and all.
     */
    private void trackGroupCamera() {
        int depth = model.path().size();
        if (depth > lastDepth) {
            while (savedCameras.size() > lastDepth) savedCameras.remove(savedCameras.size() - 1);
            savedCameras.add(new float[] { world.transform.x, world.transform.y, world.transform.scaleX, gridOx, gridOy });
            world.transform.translate(viewWidth / 2, viewHeight / 2); // origin to the view center, zoom kept
        } else if (depth < lastDepth) {
            if (depth < savedCameras.size()) {
                float[] cam = savedCameras.get(depth);
                world.transform.translate(cam[0], cam[1]).scale(cam[2]);
                gridOx = cam[3]; gridOy = cam[4];
            }
            while (savedCameras.size() > depth) savedCameras.remove(savedCameras.size() - 1);
        }
        lastDepth = depth;
    }

    static boolean isPin(GraphNode n) {
        return n instanceof net.ledok.npcsld.dialog.node.InputPinNode || n instanceof net.ledok.npcsld.dialog.node.OutputPinNode;
    }

    // ---------------------------------------------------------------- side rails (group pins)

    private void buildRails(DialogGraph g, boolean inGroup) {
        leftRail.clear();
        rightRail.clear();
        railPins.clear();
        leftRail.visible(inGroup);
        rightRail.visible(inGroup);
        if (!inGroup) { addIn = addOut = null; return; }
        Button back = Button.of(20, "◀", () -> { select(null, false); model.exitTo(model.path().size() - 1); });
        back.size(20, 18);
        leftRail.add(back).at(0, 0);
        addIn = new RailAddWidget(this, true);
        leftRail.add(addIn).at(0, 22);
        addOut = new RailAddWidget(this, false);
        rightRail.add(addOut).at(RailPinWidget.W - RailAddWidget.W, 0);
        float y = 46;
        for (GraphNode p : sortedPins(g, true)) {
            RailPinWidget w = new RailPinWidget(this, p, true);
            w.selected(selection.contains(p.id()));
            railPins.put(p.id(), w);
            leftRail.add(w).at(0, y);
            y += RailPinWidget.H + 4;
        }
        y = 24;
        for (GraphNode p : sortedPins(g, false)) {
            RailPinWidget w = new RailPinWidget(this, p, false);
            w.selected(selection.contains(p.id()));
            railPins.put(p.id(), w);
            rightRail.add(w).at(0, y);
            y += RailPinWidget.H + 4;
        }
        layoutRails();
    }

    private void layoutRails() {
        leftRail.at(4, 4);
        rightRail.at(viewWidth - RailPinWidget.W - 4, 4);
    }

    private List<GraphNode> sortedPins(DialogGraph g, boolean inputs) {
        return g.nodes().values().stream()
                .filter(n -> inputs ? n instanceof net.ledok.npcsld.dialog.node.InputPinNode : n instanceof net.ledok.npcsld.dialog.node.OutputPinNode)
                .sorted(java.util.Comparator.comparingDouble((GraphNode n) -> n.pos().y()).thenComparingDouble(n -> n.pos().x()))
                .toList();
    }

    void pinAddMenu(boolean input) {
        VectorCanvas c = canvas();
        if (c == null) return;
        float[] at = localToRoot(input ? 26 : viewWidth - 26 - 110, 46);
        ContextMenu.create().width(110)
                .item("Flow " + (input ? "input" : "output"), () -> addPin(input, PortDef.Kind.FLOW))
                .item("Value " + (input ? "input" : "output"), () -> addPin(input, PortDef.Kind.BOOL))
                .open(c, at[0], at[1]);
    }

    /** New pins go to the bottom of their rail (pin position y is the rail order). Returns the new pin's id. */
    private String addPin(boolean input, PortDef.Kind kind) {
        DialogGraph g = model.graph();
        float maxY = 0;
        for (GraphNode p : sortedPins(g, input)) maxY = Math.max(maxY, p.pos().y());
        NodePos pos = new NodePos(input ? 0 : 600, maxY + 40);
        String id = model.freshId(input ? "in" : "out");
        GraphNode pin = input ? new net.ledok.npcsld.dialog.node.InputPinNode(GraphNode.Common.of(id).withPos(pos), kind)
                : new net.ledok.npcsld.dialog.node.OutputPinNode(GraphNode.Common.of(id).withPos(pos), kind);
        model.addNode(pin);
        selectPin(id, false);
        return id;
    }

    /** May the wire being dragged from {@code from} be dropped on a rail's ⊕ to create a pin? */
    private boolean canDropOnAdd(@Nullable PortWidget from, boolean input) {
        if (from == null || EntryWidget.ID.equals(from.nodeId()) || model.path().isEmpty()) return false;
        // A ⊕ on the input rail spawns a pin whose inner port is an output, so the wire must come from an input.
        return from.port().dir() == (input ? PortDef.Direction.IN : PortDef.Direction.OUT);
    }

    /** Drop the active wire on a rail's ⊕: create a pin of the wire's kind and connect it. */
    void dropWireOnAdd(RailAddWidget add) {
        PortWidget from = wireFrom;
        if (from == null || !canDropOnAdd(from, add.input())) { cancelWire(); return; }
        boolean input = add.input();
        String id = addPin(input, from.port().kind());
        // The canvas rebuilt when the pin was added; look both ports up again before connecting.
        PortWidget target = findPort(id, PortDef.OUT, PortDef.Direction.OUT);
        if (target == null) target = findPort(id, PortDef.IN, PortDef.Direction.IN);
        PortWidget src = findPort(from.nodeId(), from.port().name(), from.port().dir());
        if (target != null && src != null) connect(src, target);
        cancelWire();
        selectPin(id, false);
    }

    /** Swap a pin with its rail neighbour (positions carry the order). */
    private void movePin(String id, int dir) {
        DialogGraph g = model.graph();
        GraphNode p = g.node(id);
        if (p == null) return;
        List<GraphNode> side = sortedPins(g, p instanceof net.ledok.npcsld.dialog.node.InputPinNode);
        int i = side.indexOf(p), j = i + dir;
        if (i < 0 || j < 0 || j >= side.size()) return;
        GraphNode other = side.get(j);
        NodePos a = p.pos(), b = other.pos();
        if (a.y() == b.y() && a.x() == b.x()) b = new NodePos(b.x(), b.y() + dir); // break exact ties
        model.edit(g.withNode(p.withPos(b)).withNode(other.withPos(a)));
    }

    void openPinMenu(RailPinWidget w, float rootX, float rootY) {
        VectorCanvas c = canvas();
        if (c == null) return;
        String id = w.pin().id();
        List<GraphNode> side = sortedPins(model.graph(), w.pin() instanceof net.ledok.npcsld.dialog.node.InputPinNode);
        int i = side.indexOf(model.graph().node(id));
        ContextMenu menu = ContextMenu.create().width(110);
        menu.item("Open", () -> openNode(id));
        menu.item(new ContextMenu.Item(net.minecraft.network.chat.Component.literal("Move up"), () -> movePin(id, -1), i > 0));
        menu.item(new ContextMenu.Item(net.minecraft.network.chat.Component.literal("Move down"), () -> movePin(id, 1), i >= 0 && i < side.size() - 1));
        menu.item("Disconnect", () -> disconnectPort(w.portWidget()));
        menu.item("Delete", () -> deletePin(id));
        menu.open(c, rootX, rootY);
    }

    private void deletePin(String id) {
        selection.remove(id);
        model.editRemovingPins(model.graph().withoutNode(id), List.of(id));
    }

    public void selectPin(String id, boolean additive) {
        if (!additive) select(null, false);
        RailPinWidget w = railPins.get(id);
        if (additive && selection.contains(id)) {
            selection.remove(id);
            if (w != null) w.selected(false);
        } else {
            selection.add(id);
            if (w != null) w.selected(true);
        }
        fireSelection();
    }

    // ---------------------------------------------------------------- coordinates

    /** Root (canvas) space → world space. */
    public float[] toWorld(float rootX, float rootY) {
        float[] l = rootToLocal(rootX, rootY);
        return world.transform.toLocal(l[0], l[1]);
    }

    public float zoom() { return world.transform.scaleX; }

    /** World-space centre of a port on a node (or on the entry widget). */
    private float @Nullable [] portWorld(String nodeId, PortDef port) {
        if (EntryWidget.ID.equals(nodeId)) {
            if (entry == null) return null;
            float[] c = entry.portCenter();
            return new float[] { entry.transform.x + c[0], entry.transform.y + c[1] };
        }
        RailPinWidget rp = railPins.get(nodeId);
        if (rp != null && rp.portWidget() != null) { // screen-fixed rail dot, converted into world space
            float[] r = rp.portWidget().localToRoot(PortWidget.SIZE / 2, PortWidget.SIZE / 2);
            return toWorld(r[0], r[1]);
        }
        NodeWidget w = widgets.get(nodeId);
        if (w == null) return null;
        float[] c = w.portCenter(port);
        return new float[] { w.transform.x + c[0], w.transform.y + c[1] };
    }

    // ---------------------------------------------------------------- selection & moving

    static String wpKey(Edge e, int index) { return e.fromNode() + "." + e.fromPort() + ">" + e.toNode() + "." + e.toPort() + "#" + index; }

    /** Number of selected reroute points. */
    public int selectedWaypoints() { return wpSelection.size(); }

    public void selectWaypoint(WaypointWidget wp, boolean additive) {
        if (!additive) select(null, false);
        String key = wpKey(wp.edge(), wp.index());
        if (additive && wpSelection.contains(key)) { wpSelection.remove(key); wp.selected(false); }
        else { wpSelection.add(key); wp.selected(true); }
        fireSelection();
    }

    public void select(@Nullable NodeWidget w, boolean additive) {
        if (!additive) {
            for (String id : selection) {
                NodeWidget o = widgets.get(id);
                if (o != null && o != w) o.selected(false);
                RailPinWidget rp = railPins.get(id);
                if (rp != null) rp.selected(false);
            }
            selection.clear();
            for (String k : wpSelection) { WaypointWidget o = waypoints.get(k); if (o != null) o.selected(false); }
            wpSelection.clear();
        }
        if (w != null) {
            if (additive && selection.contains(w.node().id())) { selection.remove(w.node().id()); w.selected(false); }
            else { selection.add(w.node().id()); w.selected(true); }
        }
        fireSelection();
    }

    public void bringToFront(NodeWidget w) { nodes.bringToFront(w); }

    public void selectIds(java.util.Collection<String> ids) {
        select(null, false);
        for (String id : ids) {
            NodeWidget w = widgets.get(id);
            if (w != null) { selection.add(id); w.selected(true); continue; }
            RailPinWidget rp = railPins.get(id);
            if (rp != null) { selection.add(id); rp.selected(true); }
        }
        fireSelection();
    }

    /** Pan so the node is centred in the view. */
    public void focusNode(String id) {
        NodeWidget w = widgets.get(id);
        if (w == null) return;
        float z = zoom();
        world.transform.translate(viewWidth / 2 - (w.transform.x + w.width() / 2) * z,
                viewHeight / 2 - (w.transform.y + w.height() / 2) * z);
    }

    public void copySelection() { model.copy(selection); }

    /** Ctrl+X: the selection moves to the clipboard (paste it into this dialog or any other). */
    public void cutSelection() {
        if (selection.isEmpty()) return;
        model.copy(selection);
        deleteSelected();
    }

    /** Ctrl+V: paste centred under the cursor (view centre before the mouse ever moved). */
    public void paste() {
        float[] at;
        if (Float.isNaN(lastMouseWorldX)) {
            float[] r = localToRoot(viewWidth / 2, viewHeight / 2);
            at = toWorld(r[0], r[1]);
        } else at = new float[] { lastMouseWorldX, lastMouseWorldY };
        selectCreated(model.pasteAt(at[0], at[1]));
    }

    /** Ctrl+D: a copy right next to the original (it lands on the clipboard like a copy). */
    public void duplicate() {
        model.copy(selection);
        selectCreated(model.paste(24, 24));
    }

    private void selectCreated(List<String> created) {
        if (!created.isEmpty()) selectIds(created);
    }

    /** Where the cursor last hovered, in world units — paste targets it. NaN until the first move. */
    private float lastMouseWorldX = Float.NaN, lastMouseWorldY = Float.NaN;

    // Drag state: where each selected thing started, plus the raw (unsnapped) distance dragged so far.
    // Snapping applies to origin + accumulated delta, so widgets jump cell to cell live without drifting.
    private final Map<String, float[]> moveOrigins = new LinkedHashMap<>();
    private final Map<String, float[]> wpMoveOrigins = new LinkedHashMap<>();
    private float moveAccX, moveAccY;

    /** Called when a node / waypoint drag starts (after the selection settled). */
    void beginMove() {
        moveAccX = moveAccY = 0;
        moveOrigins.clear();
        wpMoveOrigins.clear();
        for (String id : selection) {
            NodeWidget w = widgets.get(id);
            if (w != null) moveOrigins.put(id, new float[] { w.transform.x, w.transform.y });
        }
        for (String k : wpSelection) {
            WaypointWidget wp = waypoints.get(k);
            if (wp != null) wpMoveOrigins.put(k, wp.center());
        }
    }

    void moveSelected(float dx, float dy) {
        moveAccX += dx; moveAccY += dy;
        EditorSettings s = EditorSettings.get();
        for (var en : moveOrigins.entrySet()) {
            NodeWidget w = widgets.get(en.getKey());
            if (w == null) continue;
            float nx = en.getValue()[0] + moveAccX, ny = en.getValue()[1] + moveAccY;
            w.transform.translate(s.snapNodes ? s.snapNodeX(nx) : nx, s.snapNodes ? s.snapNodeY(ny) : ny);
        }
        for (var en : wpMoveOrigins.entrySet()) {
            WaypointWidget wp = waypoints.get(en.getKey());
            if (wp == null) continue;
            float cx = en.getValue()[0] + moveAccX, cy = en.getValue()[1] + moveAccY;
            if (s.snapWaypoints) { cx = s.snapWaypointX(cx); cy = s.snapWaypointY(cy); }
            wp.centerAt(cx, cy);
            moveWaypointLive(wp.edge(), wp.index(), cx, cy);
        }
    }

    /** Push the drag as one undo step (positions snap to the grid when enabled in the settings). */
    void commitMove() {
        EditorSettings s = EditorSettings.get();
        DialogGraph g = model.graph();
        DialogGraph before = g;
        for (String id : selection) {
            NodeWidget w = widgets.get(id);
            GraphNode n = g.node(id);
            if (w != null && n != null) g = g.withNode(n.withPos(new NodePos(s.snapNodeX(w.transform.x), s.snapNodeY(w.transform.y))));
        }
        for (String k : wpSelection) {
            WaypointWidget wp = waypoints.get(k);
            if (wp == null) continue;
            Edge current = g.findEdge(wp.edge()).orElse(null);
            if (current == null || wp.index() >= current.points().size()) continue;
            float[] c = wp.center();
            g = g.withEdge(current.withPoint(wp.index(), new NodePos(s.snapWaypointX(c[0]), s.snapWaypointY(c[1]))));
        }
        if (g != before) model.edit(g);
    }

    public void deleteSelected() {
        DialogGraph g = model.graph();
        List<String> pinIds = new ArrayList<>();
        for (String id : selection) {
            if (g.node(id) != null && isPin(g.node(id))) pinIds.add(id);
            g = g.withoutNode(id);
        }
        // Selected reroute points: remove per edge, highest index first so indices stay valid.
        Map<Edge, List<Integer>> byEdge = new LinkedHashMap<>();
        for (String k : wpSelection) {
            WaypointWidget wp = waypoints.get(k);
            if (wp != null) byEdge.computeIfAbsent(wp.edge(), e -> new ArrayList<>()).add(wp.index());
        }
        for (var en : byEdge.entrySet()) {
            Edge current = g.findEdge(en.getKey()).orElse(null);
            if (current == null) continue;
            en.getValue().sort(java.util.Collections.reverseOrder());
            for (int i : en.getValue()) if (i < current.points().size()) current = current.withoutPoint(i);
            g = g.withEdge(current);
        }
        selection.clear();
        wpSelection.clear();
        model.editRemovingPins(g, pinIds); // plain edit when no pins were removed
    }

    /** What the settings' "apply" snaps: everything, this level, this level plus nested groups, or the selection. */
    public enum SnapScope { EVERYTHING, LEVEL, LEVEL_AND_BELOW, SELECTED }

    /** Snap already-placed nodes (or wire reroute points) to the configured grid, one undo step. */
    public void applySnap(boolean toNodes, SnapScope scope) {
        EditorSettings s = EditorSettings.get();
        if (!toNodes && scope == SnapScope.SELECTED) { snapSelectedWaypoints(s); return; }
        if (scope == SnapScope.EVERYTHING) {
            model.editRoot(snapGraph(model.root(), true, null, toNodes, s));
            return;
        }
        boolean recurse = scope == SnapScope.LEVEL_AND_BELOW;
        Set<String> only = scope == SnapScope.SELECTED ? selection : null;
        model.edit(snapGraph(model.graph(), recurse, only, toNodes, s));
    }

    private DialogGraph snapGraph(DialogGraph g, boolean recurse, @Nullable Set<String> only, boolean toNodes, EditorSettings s) {
        List<GraphNode> ns = new ArrayList<>();
        for (GraphNode n : g.nodes().values()) {
            GraphNode m = n;
            if (recurse && m instanceof GroupNode grp) m = grp.withGraph(snapGraph(grp.graph(), true, null, toNodes, s));
            boolean picked = only == null || only.contains(n.id());
            if (toNodes && picked && !isPin(m)) {
                m = m.withPos(new NodePos(EditorSettings.snap(m.pos().x(), s.nodeGridX), EditorSettings.snap(m.pos().y(), s.nodeGridY)));
            }
            ns.add(m);
        }
        List<Edge> es = g.edges();
        if (!toNodes) {
            es = g.edges().stream().map(e -> new Edge(e.fromNode(), e.fromPort(), e.toNode(), e.toPort(),
                    e.points().stream().map(p -> new NodePos(
                            EditorSettings.snap(p.x(), s.waypointGridX), EditorSettings.snap(p.y(), s.waypointGridY))).toList())).toList();
        }
        return new DialogGraph(g.title(), g.comment(), ns, es, g.entries());
    }

    private void snapSelectedWaypoints(EditorSettings s) {
        DialogGraph g = model.graph();
        for (String k : wpSelection) {
            WaypointWidget wp = waypoints.get(k);
            if (wp == null) continue;
            Edge current = g.findEdge(wp.edge()).orElse(null);
            if (current == null || wp.index() >= current.points().size()) continue;
            NodePos p = current.points().get(wp.index());
            g = g.withEdge(current.withPoint(wp.index(), new NodePos(
                    EditorSettings.snap(p.x(), s.waypointGridX), EditorSettings.snap(p.y(), s.waypointGridY))));
        }
        if (g != model.graph()) model.edit(g);
    }

    public void addNodeAt(NodeType<?> type, float worldX, float worldY) {
        EditorSettings s = EditorSettings.get();
        GraphNode n = NodeFactory.create(type, model, new NodePos(s.snapNodeX(worldX), s.snapNodeY(worldY)));
        model.addNode(n);
        selection.clear();
        selection.add(n.id());
        NodeWidget w = widgets.get(n.id());
        if (w != null) w.selected(true);
    }

    // ---------------------------------------------------------------- wires

    private List<PortWidget> allPorts() {
        List<PortWidget> all = new ArrayList<>(entry == null ? List.of() : entry.ports());
        for (NodeWidget w : widgets.values()) all.addAll(w.ports());
        for (RailPinWidget w : railPins.values()) if (w.portWidget() != null) all.add(w.portWidget());
        return all;
    }

    void beginWire(PortWidget from) {
        cancelWire();
        wireFrom = from;
        float[] c = from.localToRoot(PortWidget.SIZE / 2, PortWidget.SIZE / 2);
        wireX = c[0]; wireY = c[1];
        for (PortWidget p : allPorts()) p.candidate(canConnect(from, p));
        if (addIn != null) addIn.candidate(canDropOnAdd(from, true));
        if (addOut != null) addOut.candidate(canDropOnAdd(from, false));
    }

    public void cancelWire() {
        if (wireTarget != null) wireTarget.target(false);
        for (PortWidget p : allPorts()) p.candidate(false);
        if (wireAddTarget != null) wireAddTarget.target(false);
        if (addIn != null) { addIn.candidate(false); addIn.target(false); }
        if (addOut != null) { addOut.candidate(false); addOut.target(false); }
        wireFrom = null;
        wireTarget = null;
        wireAddTarget = null;
        wireMenuOpen = false;
        wireSticky = false;
    }

    public boolean isWireActive() { return wireFrom != null; }
    boolean isWireSticky() { return wireSticky && wireFrom != null; }
    void makeWireSticky() { wireSticky = wireFrom != null; }

    /** Remove every edge attached to one port (RMB on a port). */
    void disconnectPort(PortWidget port) {
        if (EntryWidget.ID.equals(port.nodeId())) { if (!model.graph().entries().isEmpty()) model.edit(model.graph().withEntries(List.of())); return; }
        DialogGraph g = model.graph();
        List<Edge> edges = port.port().dir() == PortDef.Direction.OUT
                ? g.outgoing(port.nodeId(), port.port().name())
                : g.incoming(port.nodeId(), port.port().name());
        for (Edge e : edges) g = g.withoutEdge(e);
        if (g != model.graph()) model.edit(g);
    }

    private @Nullable PortWidget findPort(String nodeId, String portName, PortDef.Direction dir) {
        List<PortWidget> list = EntryWidget.ID.equals(nodeId) ? (entry == null ? List.of() : entry.ports())
                : railPins.containsKey(nodeId) ? (railPins.get(nodeId).portWidget() == null ? List.of() : List.of(railPins.get(nodeId).portWidget()))
                : widgets.containsKey(nodeId) ? widgets.get(nodeId).ports() : List.of();
        for (PortWidget p : list) if (p.port().name().equals(portName) && p.port().dir() == dir) return p;
        return null;
    }

    void updateWire(float rootX, float rootY) {
        wireX = rootX; wireY = rootY;
        VectorCanvas c = canvas();
        PortWidget target = null;
        RailAddWidget addTarget = null;
        if (c != null) {
            CanvasGroup.Hit hit = c.pick(rootX, rootY);
            if (hit != null) for (CanvasNode n : hit.path()) {
                if (n instanceof PortWidget p) target = p;
                else if (n instanceof RailAddWidget a) addTarget = a;
            }
        }
        if (target != wireTarget) {
            if (wireTarget != null) wireTarget.target(false);
            wireTarget = target != null && canConnect(wireFrom, target) ? target : null;
            if (wireTarget != null) wireTarget.target(true);
        }
        if (wireTarget != null || (addTarget != null && !canDropOnAdd(wireFrom, addTarget.input()))) addTarget = null;
        if (addTarget != wireAddTarget) {
            if (wireAddTarget != null) wireAddTarget.target(false);
            wireAddTarget = addTarget;
            if (wireAddTarget != null) wireAddTarget.target(true);
        }
    }

    /** Ports connect in either drag direction: one output, one input, same kind, different nodes. */
    private boolean canConnect(@Nullable PortWidget a, PortWidget b) {
        if (a == null || a == b || a.nodeId().equals(b.nodeId())) return false;
        if (a.port().dir() == b.port().dir()) return false;
        PortWidget out = a.port().dir() == PortDef.Direction.OUT ? a : b;
        PortWidget in = out == a ? b : a;
        if (EntryWidget.ID.equals(in.nodeId())) return false;
        GraphNode inNode = model.graph().node(in.nodeId());
        if (inNode == null) return false;
        // A spare port on a node already at its slot cap cannot accept anything; refuse it here too, or the
        // editor glows a target that connect() then silently drops.
        DialogGraph graph = model.graph();
        if (spareIsFull(graph, out.nodeId(), out.port().name())
                || spareIsFull(graph, in.nodeId(), in.port().name())) return false;
        if (EntryWidget.ID.equals(out.nodeId())) {
            if (!GraphRules.entryAllowed(inNode.type(), in.port())) return false;
            // The conversation enters a group through its topmost flow input pin only.
            if (inNode instanceof GroupNode grp) {
                return grp.firstFlowInput().map(p -> p.id().equals(in.port().name())).orElse(false);
            }
            return true;
        }
        GraphNode outNode = model.graph().node(out.nodeId());
        return outNode != null && GraphRules.linkProblem(outNode, out.port(), inNode, in.port()) == null;
    }

    /** Ordered (output, input) pair for two connectable ports. */
    private static PortWidget[] orient(PortWidget a, PortWidget b) {
        return a.port().dir() == PortDef.Direction.OUT ? new PortWidget[] { a, b } : new PortWidget[] { b, a };
    }

    void endWire(float rootX, float rootY) {
        updateWire(rootX, rootY);
        if (wireFrom == null) return;
        if (wireTarget != null) {
            connect(wireFrom, wireTarget);
            cancelWire();
            return;
        }
        if (wireAddTarget != null) { // dropped on a rail's ⊕: create the matching pin and connect
            dropWireOnAdd(wireAddTarget);
            return;
        }
        wireSticky = false;
        // Dropped on empty space: offer to create a connected node there (wire stays visible until chosen/dismissed).
        VectorCanvas c = canvas();
        if (c == null || !bounds().contains(rootToLocal(rootX, rootY)[0], rootToLocal(rootX, rootY)[1])) { cancelWire(); return; }
        float[] w = toWorld(rootX, rootY);
        PortWidget from = wireFrom;
        ContextMenu menu = ContextMenu.create().width(120);
        boolean any = false;
        boolean[] questHeader = { false };
        boolean insideGroup = !model.path().isEmpty();
        for (NodeFactory.Entry e : NodeFactory.PALETTE) {
            if (!NodeFactory.availableAt(e.type(), insideGroup)) continue;
            PortDef match = compatiblePort(from, e.type());
            if (match == null) continue;
            any = true;
            if (NodeFactory.isQuest(e.type()) && !questHeader[0]) { questHeader[0] = true; menu.separator(); }
            menu.item("Add " + e.label(), () -> {
                GraphNode n = NodeFactory.create(e.type(), model, new NodePos(
                        Math.round(from.port().dir() == PortDef.Direction.OUT ? w[0] : w[0] - NodeWidget.WIDTH), Math.round(w[1] - NodeWidget.HEADER)));
                model.addNode(n);
                PortWidget target = findPort(n.id(), match.name(), match.dir());
                PortWidget src = findPort(from.nodeId(), from.port().name(), from.port().dir());
                if (target != null && src != null) connect(src, target);
                selectIds(List.of(n.id()));
                cancelWire();
            });
        }
        if (!any) { cancelWire(); return; }
        wireMenuOpen = true;
        menu.open(c, rootX, rootY);
    }

    /** First port on a node type that could take the dragged wire. */
    private @Nullable PortDef compatiblePort(PortWidget from, NodeType<?> type) {
        PortDef.Direction want = from.port().dir() == PortDef.Direction.OUT ? PortDef.Direction.IN : PortDef.Direction.OUT;
        boolean fromEntry = EntryWidget.ID.equals(from.nodeId());
        GraphNode fromNode = model.graph().node(from.nodeId());
        if (!fromEntry && fromNode == null) return null;
        for (PortDef p : NodeFactory.templatePorts(type)) {
            if (p.dir() != want) continue;
            if (fromEntry) { if (GraphRules.entryAllowed(type, p)) return p; else continue; }
            boolean ok = want == PortDef.Direction.IN
                    ? GraphRules.linkProblem(fromNode.type(), from.port(), type, p) == null
                    : GraphRules.linkProblem(type, p, fromNode.type(), from.port()) == null;
            if (ok) return p;
        }
        return null;
    }

    /** Connect two ports (either order). Dragging an existing connection again removes it. */
    private void connect(PortWidget a, PortWidget b) {
        PortWidget[] o = orient(a, b);
        PortWidget out = o[0], in = o[1];
        if (EntryWidget.ID.equals(out.nodeId())) {
            DialogGraph g = model.graph();
            model.edit(g.hasEntry(in.nodeId()) ? g.withoutEntry(in.nodeId()) : g.withEntry(in.nodeId())); // toggle
            return;
        }
        Edge edge = Edge.of(out.nodeId(), out.port().name(), in.nodeId(), in.port().name());
        DialogGraph g = model.graph();
        if (g.findEdge(edge).isPresent()) { model.removeEdge(edge); return; } // toggle off
        if (!out.port().multi()) for (Edge old : g.outgoing(edge.fromNode(), edge.fromPort())) g = g.withoutEdge(old);
        if (!in.port().multi()) for (Edge old : g.incoming(edge.toNode(), edge.toPort())) g = g.withoutEdge(old);
        // Wiring an expandable node's spare port turns it into a real slot (a fresh spare appears after it).
        // Either end of the wire can be the spare: Random and Split grow outputs, Merge grows inputs. At the
        // slot cap the node cannot grow, and the wire would sit on a spare that the next prune throws away —
        // so refuse it rather than accept an edge that quietly disappears.
        if (spareIsFull(g, out.nodeId(), out.port().name()) || spareIsFull(g, in.nodeId(), in.port().name())) return;
        g = growIfSpare(g, out.nodeId(), out.port().name());
        g = growIfSpare(g, in.nodeId(), in.port().name());
        model.edit(g.withEdge(edge));
    }

    private static DialogGraph growIfSpare(DialogGraph g, String nodeId, String port) {
        return g.node(nodeId) instanceof net.ledok.npcsld.dialog.node.ExpandableNode ex && port.equals(ex.sparePort())
                ? g.withNode(ex.grown()) : g;
    }

    /** True when this is a spare port on a node that has already hit its slot cap. */
    private static boolean spareIsFull(DialogGraph g, String nodeId, String port) {
        return g.node(nodeId) instanceof net.ledok.npcsld.dialog.node.ExpandableNode ex
                && port.equals(ex.sparePort())
                && ((net.ledok.npcsld.dialog.node.ExpandableNode) ex.grown()).slots() <= ex.slots();
    }

    // ---------------------------------------------------------------- waypoints

    /** Control points of an edge's wire in world space: from-port, waypoints, to-port (null if a node is missing). */
    private float @Nullable [][] wirePoints(Edge e) {
        DialogGraph g = model.graph();
        GraphNode from = g.node(e.fromNode()), to = g.node(e.toNode());
        if (from == null || to == null) return null;
        PortDef fp = from.port(e.fromPort(), PortDef.Direction.OUT).orElse(null);
        PortDef tp = to.port(e.toPort(), PortDef.Direction.IN).orElse(null);
        if (fp == null || tp == null) return null;
        float[] a = portWorld(e.fromNode(), fp), b = portWorld(e.toNode(), tp);
        if (a == null || b == null) return null;
        float[][] pts = new float[e.points().size() + 2][];
        pts[0] = a;
        for (int i = 0; i < e.points().size(); i++) pts[i + 1] = new float[] { e.points().get(i).x(), e.points().get(i).y() };
        pts[pts.length - 1] = b;
        return pts;
    }

    /**
     * Bezier control points for each segment of a wire through {@code pts}: ports keep horizontal tangents,
     * waypoints get continuous (Catmull-Rom) tangents so the curve flows through them without loops.
     * Returns [segment][c0x,c0y,c1x,c1y,c2x,c2y,c3x,c3y].
     */
    private static float[][] wireSegments(float[][] pts) {
        int n = pts.length;
        float[][] tan = new float[n][];
        for (int i = 0; i < n; i++) {
            if (i == 0 || i == n - 1) {
                float[] o = i == 0 ? pts[1] : pts[n - 2];
                float d = Math.max(30, Math.abs(o[0] - pts[i][0]) / 2);
                tan[i] = new float[] { 3 * d, 0 };
            } else {
                tan[i] = new float[] { (pts[i + 1][0] - pts[i - 1][0]) * 0.75f, (pts[i + 1][1] - pts[i - 1][1]) * 0.75f };
            }
        }
        float[][] out = new float[n - 1][];
        for (int i = 0; i < n - 1; i++) {
            out[i] = new float[] {
                    pts[i][0], pts[i][1],
                    pts[i][0] + tan[i][0] / 3, pts[i][1] + tan[i][1] / 3,
                    pts[i + 1][0] - tan[i + 1][0] / 3, pts[i + 1][1] - tan[i + 1][1] / 3,
                    pts[i + 1][0], pts[i + 1][1] };
        }
        return out;
    }

    private static List<org.joml.Vector2f> flatten(float[] c) {
        return Path2D.create().tolerance(1f).moveTo(c[0], c[1]).cubicTo(c[2], c[3], c[4], c[5], c[6], c[7]).contours().get(0).points();
    }

    /** One polyline per original wire segment (pts[i] → pts[i+1]), following the configured wire style. */
    private List<List<org.joml.Vector2f>> stylePolylines(float[][] pts) {
        EditorSettings.WireStyle style = EditorSettings.get().wireStyle;
        List<List<org.joml.Vector2f>> out = new ArrayList<>();
        if (style == EditorSettings.WireStyle.CURVES) {
            for (float[] c : wireSegments(pts)) out.add(flatten(c));
            return out;
        }
        for (int i = 0; i < pts.length - 1; i++) {
            float[] a = pts[i], b = pts[i + 1];
            List<org.joml.Vector2f> seg = new ArrayList<>();
            seg.add(new org.joml.Vector2f(a[0], a[1]));
            if (style == EditorSettings.WireStyle.SQUARE && a[1] != b[1]) { // right-angle elbow through the midpoint
                float mx = (a[0] + b[0]) / 2;
                seg.add(new org.joml.Vector2f(mx, a[1]));
                seg.add(new org.joml.Vector2f(mx, b[1]));
            }
            seg.add(new org.joml.Vector2f(b[0], b[1]));
            out.add(seg);
        }
        return out;
    }

    /** Double-click on a wire inserts a waypoint there. */
    private boolean addWaypointAt(float wx, float wy) {
        float best = 6 / zoom();
        Edge bestEdge = null;
        int bestSeg = -1;
        for (Edge e : model.graph().edges()) {
            float[][] pts = wirePoints(e);
            if (pts == null) continue;
            List<List<org.joml.Vector2f>> segs = stylePolylines(pts);
            for (int sIdx = 0; sIdx < segs.size(); sIdx++) {
                List<org.joml.Vector2f> poly = segs.get(sIdx);
                for (int i = 0; i < poly.size() - 1; i++) {
                    float dist = distToSegment(wx, wy, poly.get(i).x, poly.get(i).y, poly.get(i + 1).x, poly.get(i + 1).y);
                    if (dist < best) { best = dist; bestEdge = e; bestSeg = sIdx; }
                }
            }
        }
        if (bestEdge == null) return false;
        model.edit(model.graph().withEdge(bestEdge.withPointInserted(bestSeg, new NodePos(Math.round(wx), Math.round(wy)))));
        return true;
    }

    private static float distToSegment(float px, float py, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay;
        float len2 = dx * dx + dy * dy;
        float t = len2 == 0 ? 0 : Mth.clamp(((px - ax) * dx + (py - ay) * dy) / len2, 0, 1);
        float cx = ax + t * dx - px, cy = ay + t * dy - py;
        return (float) Math.sqrt(cx * cx + cy * cy);
    }

    void moveWaypointLive(Edge edge, int index, float wx, float wy) {
        DialogGraph g = model.graph();
        Edge current = g.findEdge(edge).orElse(null);
        if (current == null || index >= current.points().size()) return;
        model.setEdgeLive(current.withPoint(index, new NodePos(wx, wy)));
    }

    void commitWaypoint(Edge edge, int index, float wx, float wy) {
        DialogGraph g = model.graph();
        Edge current = g.findEdge(edge).orElse(null);
        if (current == null || index >= current.points().size()) return;
        EditorSettings s = EditorSettings.get();
        model.edit(g.withEdge(current.withPoint(index, new NodePos(s.snapWaypointX(wx), s.snapWaypointY(wy)))));
    }

    void removeWaypoint(Edge edge, int index) {
        Edge current = model.graph().findEdge(edge).orElse(null);
        if (current == null || index >= current.points().size()) return;
        model.edit(model.graph().withEdge(current.withoutPoint(index)));
    }

    // ---------------------------------------------------------------- menus

    void openNodeMenu(NodeWidget w, float rootX, float rootY) {
        VectorCanvas c = canvas();
        if (c == null) return;
        ContextMenu menu = ContextMenu.create();
        if (w.node() instanceof GroupNode) {
            menu.item("Open group", () -> openGroup(w.node().id()));
            menu.item("Edit", () -> openNode(w.node().id()));
        } else {
            menu.item("Open", () -> openNode(w.node().id()));
        }
        menu.item("Copy", "Ctrl+C", this::copySelection)
                .item("Cut", "Ctrl+X", this::cutSelection)
                .item("Delete", "Del", this::deleteSelected)
                .item("Disconnect all", () -> {
                    DialogGraph g = model.graph();
                    for (Edge e : g.outgoing(w.node().id())) g = g.withoutEdge(e);
                    for (Edge e : g.incoming(w.node().id())) g = g.withoutEdge(e);
                    model.edit(g);
                })
                .open(c, rootX, rootY);
    }

    /** Enter a group node (double-click, menu, inspector). */
    public void openGroup(String id) {
        select(null, false);
        model.enter(id);
    }

    private void openCanvasMenu(float rootX, float rootY) {
        VectorCanvas c = canvas();
        if (c == null) return;
        float[] w = toWorld(rootX, rootY);
        ContextMenu menu = ContextMenu.create().width(120);
        boolean insideGroup = !model.path().isEmpty();
        for (NodeFactory.Entry e : NodeFactory.PALETTE) {
            if (NodeFactory.availableAt(e.type(), insideGroup) && !NodeFactory.isQuest(e.type())) menu.item("Add " + e.label(), () -> addNodeAt(e.type(), w[0], w[1]));
        }
        menu.submenu("Quest", () -> {
            ContextMenu quest = ContextMenu.create().width(170);
            for (NodeFactory.Entry e : NodeFactory.PALETTE) {
                if (NodeFactory.isQuest(e.type())) quest.item("Add " + e.label(), () -> addNodeAt(e.type(), w[0], w[1]));
            }
            quest.separator();
            quest.item("Insert a ready quest…", () -> QuestTemplatePopup.insert(c, this, w[0], w[1]));
            quest.item(new ContextMenu.Item(net.minecraft.network.chat.Component.literal("Save selection as a template…"),
                    () -> QuestTemplatePopup.save(c, this), !selection.isEmpty()));
            return quest;
        });
        if (model.hasClipboard()) menu.item("Paste", "Ctrl+V", () -> selectCreated(model.pasteAt(w[0], w[1])));
        menu.item("Reset view", () -> { world.transform.translate(40, 40).scale(1); gridOx = gridOy = 0; });
        menu.open(c, rootX, rootY);
    }

    // ---------------------------------------------------------------- input (empty space)

    @Override
    public boolean onMouseMove(float x, float y) {
        float[] root = localToRoot(x, y);
        // Tracked in world units: zooming is about the cursor, so the point stays put between moves.
        float[] w = toWorld(root[0], root[1]);
        lastMouseWorldX = w[0];
        lastMouseWorldY = w[1];
        if (isWireSticky()) updateWire(root[0], root[1]);
        return false;
    }

    @Override
    public boolean onMouseDown(float x, float y, int button) {
        if (isWireSticky()) {
            float[] root = localToRoot(x, y);
            if (button == 0) endWire(root[0], root[1]); else cancelWire();
            return true;
        }
        if (button == 2) { panning = true; return true; }
        if (button == 0) {
            long now = System.currentTimeMillis();
            boolean dbl = now - lastClickAt < 350 && Math.abs(x - lastClickX) < 4 && Math.abs(y - lastClickY) < 4;
            lastClickAt = now; lastClickX = x; lastClickY = y;
            if (dbl) {
                float[] w = world.transform.toLocal(x, y);
                if (addWaypointAt(w[0], w[1])) { lastClickAt = 0; return true; }
            }
            if (!net.minecraft.client.gui.screens.Screen.hasShiftDown()) select(null, false);
            banding = true;
            bandX0 = bandX1 = x; bandY0 = bandY1 = y;
            return true;
        }
        if (button == 1) {
            float[] root = localToRoot(x, y);
            openCanvasMenu(root[0], root[1]);
            return true;
        }
        return false;
    }

    @Override
    public void onMouseDrag(float x, float y, float dx, float dy, int button) {
        if (panning) {
            world.transform.translate(world.transform.x + dx, world.transform.y + dy);
            gridOx += dx; gridOy += dy;
        }
        if (banding) { bandX1 = x; bandY1 = y; }
    }

    @Override
    public void onMouseUp(float x, float y, int button) {
        panning = false;
        if (banding) {
            banding = false;
            float[] a = world.transform.toLocal(Math.min(bandX0, bandX1), Math.min(bandY0, bandY1));
            float[] b = world.transform.toLocal(Math.max(bandX0, bandX1), Math.max(bandY0, bandY1));
            if (b[0] - a[0] < 2 && b[1] - a[1] < 2) return; // a click, not a drag
            for (NodeWidget w : widgets.values()) {
                float wx0 = w.transform.x, wy0 = w.transform.y, wx1 = wx0 + w.width(), wy1 = wy0 + w.height();
                boolean overlaps = wx0 < b[0] && wx1 > a[0] && wy0 < b[1] && wy1 > a[1];
                if (overlaps && !selection.contains(w.node().id())) { selection.add(w.node().id()); w.selected(true); }
            }
            for (var en : waypoints.entrySet()) {
                float[] c = en.getValue().center();
                if (c[0] >= a[0] && c[0] <= b[0] && c[1] >= a[1] && c[1] <= b[1] && wpSelection.add(en.getKey())) en.getValue().selected(true);
            }
            fireSelection();
        }
    }

    @Override public Cursor cursor() { return panning ? Cursor.MOVE : Cursor.DEFAULT; }

    @Override
    public boolean onScroll(float x, float y, double delta) {
        float old = zoom();
        float z = Mth.clamp(old * (float) Math.pow(1.1, delta), MIN_ZOOM, MAX_ZOOM);
        float f = z / old;
        // Zoom about the cursor: keep the world point under (x, y) fixed.
        world.transform.translate(x - (x - world.transform.x) * f, y - (y - world.transform.y) * f).scale(z);
        return true;
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void draw(CanvasRenderContext ctx) {
        VectorCanvas c = canvas();
        if (wireMenuOpen && c != null && !c.hasPopup()) cancelWire(); // menu dismissed → discard the wire
        ctx.pushClip(bounds());
        drawGrid(ctx);
        super.draw(ctx);
        if (banding) {
            float x = Math.min(bandX0, bandX1), y = Math.min(bandY0, bandY1);
            Shapes.rect(x, y, Math.abs(bandX1 - bandX0), Math.abs(bandY1 - bandY0))
                    .fill(0x303A86FF).stroke(Stroke.of(0xFF3A86FF, 1)).render(ctx);
        }
        ctx.popClip();
    }

    public Map<String, List<GraphValidator.Problem>> problems() { return problems; }

    private void drawGrid(CanvasRenderContext ctx) {
        EditorSettings s = EditorSettings.get();
        float stepX, stepY, ox, oy;
        if (s.snapNodes) {
            // Grid pinned to the world at the snap spacing, so the lines are exactly where nodes will land.
            stepX = s.nodeGridX * zoom();
            stepY = s.nodeGridY * zoom();
            while (stepX < 8) stepX *= 2; // show every 2nd/4th line when zoomed far out
            while (stepY < 8) stepY *= 2;
            ox = ((world.transform.x % stepX) + stepX) % stepX;
            oy = ((world.transform.y % stepY) + stepY) % stepY;
        } else {
            // Decorative: fixed spacing regardless of zoom; slides with panning so movement stays readable.
            stepX = stepY = 17;
            ox = ((gridOx % stepX) + stepX) % stepX;
            oy = ((gridOy % stepY) + stepY) % stepY;
        }
        Path2D grid = Path2D.create();
        for (float x = ox; x < viewWidth; x += stepX) grid.moveTo(x, 0).lineTo(x, viewHeight);
        for (float y = oy; y < viewHeight; y += stepY) grid.moveTo(0, y).lineTo(viewWidth, y);
        Tessellator.stroke(ctx, grid.contours(), Stroke.of(0x18FFFFFF, 1));
    }

    // ---------------------------------------------------------------- wire chain colors

    /** The base (uncolored) flow wire; also what everything draws in when colored wires are off. */
    private static final int WIRE_BASE = 0xFFE0E0E0;
    /**
     * Branch colors, handed out round-robin as the graph is walked from the entries. Picked to read on
     * the dark canvas and to stay away from both the amber value wires and the orange entry wire.
     */
    private static final int[] WIRE_PALETTE = {
            0xFF4D8DFF, // blue
            0xFF6FDD62, // green
            0xFFFF5FA2, // pink
            0xFFF2D94E, // yellow
            0xFF3FD5E0, // cyan
            0xFFFF7052, // red
            0xFFB07FFF, // purple
            0xFF7FE0B8, // mint
    };

    /** Cache: colors are a pure function of the (immutable) graph, so they live as long as it does. */
    private @Nullable DialogGraph wireColorGraph;
    private Map<Edge, Integer> wireColors = Map.of();

    private int wireColor(DialogGraph g, Edge e) {
        if (!EditorSettings.get().colorWires) return WIRE_BASE;
        if (wireColorGraph != g) {
            wireColors = computeWireColors(g);
            wireColorGraph = g;
        }
        return wireColors.getOrDefault(e, WIRE_BASE);
    }

    /**
     * Follow-the-branch coloring: an entry target starts on the base color, a node's first outgoing flow
     * wire keeps the node's color, and every further wire out of it starts the next palette color — the
     * wire's target inherits it, so each branch stays one readable thread. Walked breadth-first from the
     * entries (then any node nothing flows into, then leftover cycles), always in stored order, so the
     * same graph always paints the same and only rewiring reshuffles colors.
     */
    private Map<Edge, Integer> computeWireColors(DialogGraph g) {
        Map<Edge, Integer> colors = new HashMap<>();
        Map<String, Integer> nodeColor = new HashMap<>();
        Map<String, List<Edge>> flowOut = new LinkedHashMap<>();
        Set<String> hasIncoming = new HashSet<>();
        for (Edge e : g.edges()) {
            GraphNode from = g.node(e.fromNode());
            boolean flow = from != null && from.port(e.fromPort(), PortDef.Direction.OUT)
                    .map(p -> p.kind() == PortDef.Kind.FLOW).orElse(true);
            if (!flow || g.node(e.toNode()) == null) continue;
            flowOut.computeIfAbsent(e.fromNode(), k -> new ArrayList<>()).add(e);
            hasIncoming.add(e.toNode());
        }
        java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        for (EntryEdge en : g.entries()) if (seen.add(en.target())) queue.add(en.target());
        for (String id : flowOut.keySet()) if (!hasIncoming.contains(id) && seen.add(id)) queue.add(id);
        int next = 0;
        Set<String> visited = new HashSet<>();
        while (true) {
            while (!queue.isEmpty()) {
                String id = queue.poll();
                if (!visited.add(id)) continue;
                int own = nodeColor.getOrDefault(id, WIRE_BASE);
                boolean first = true;
                for (Edge e : flowOut.getOrDefault(id, List.of())) {
                    int c = first ? own : WIRE_PALETTE[next++ % WIRE_PALETTE.length];
                    first = false;
                    colors.put(e, c);
                    nodeColor.putIfAbsent(e.toNode(), c);
                    if (!visited.contains(e.toNode())) queue.add(e.toNode());
                }
            }
            // A cycle no root reaches still deserves stable colors: seed it from its first node.
            String leftover = flowOut.keySet().stream().filter(id -> !visited.contains(id)).findFirst().orElse(null);
            if (leftover == null) return colors;
            queue.add(leftover);
        }
    }

    /** Draws all edges (and the wire being dragged) in world space, under the nodes. */
    private final class WireLayer extends CanvasNode {
        WireLayer() { pickable(false); }

        @Override
        protected void draw(CanvasRenderContext ctx) {
            DialogGraph g = model.graph();
            for (Edge e : g.edges()) {
                float[][] pts = wirePoints(e);
                if (pts == null) continue;
                GraphNode from = g.node(e.fromNode());
                boolean flow = from != null && from.port(e.fromPort(), PortDef.Direction.OUT).map(p -> p.kind() == PortDef.Kind.FLOW).orElse(true);
                int color = flow ? wireColor(g, e) : 0xFFFFB703;
                // What a quest follows by itself, without anybody talking, is dashed.
                if (from instanceof net.ledok.npcsld.dialog.node.QuestNode && !e.fromPort().equals(PortDef.NEXT)
                        && (e.fromPort().equals(net.ledok.npcsld.dialog.node.QuestNode.ADVANCED) || e.fromPort().equals(net.ledok.npcsld.dialog.node.QuestStartNode.FAILED_PORT))) {
                    dashed(ctx, pts, color, 1.5f);
                } else drawWire(ctx, pts, color, 1.5f);
            }
            for (EntryEdge en : g.entries()) {
                float[] a = portWorld(EntryWidget.ID, EntryWidget.port());
                NodeWidget target = widgets.get(en.target());
                if (a == null || target == null) continue;
                float[] c = target.entryPortCenter();
                drawWire(ctx, new float[][] { a, { target.transform.x + c[0], target.transform.y + c[1] } }, NodeFactory.ENTRY_COLOR, 1.5f);
            }
            if (wireFrom != null) {
                float[] a = wireFrom.localToRoot(PortWidget.SIZE / 2, PortWidget.SIZE / 2);
                float[] wa = toWorld(a[0], a[1]), wb = toWorld(wireX, wireY);
                drawWire(ctx, new float[][] { wa, wb }, wireTarget != null || wireAddTarget != null ? 0xFF80FF80 : 0x80FFFFFF, 2f);
            }
        }

        private void drawWire(CanvasRenderContext ctx, float[][] pts, int color, float width) {
            if (EditorSettings.get().wireStyle == EditorSettings.WireStyle.CURVES) {
                for (float[] c : wireSegments(pts)) curve(ctx, c, color, width);
            } else {
                for (List<org.joml.Vector2f> poly : stylePolylines(pts)) polyline(ctx, poly, color, width);
            }
        }

        private void dashed(CanvasRenderContext ctx, float[][] pts, int color, float width) {
            List<List<org.joml.Vector2f>> lines = stylePolylines(pts);
            float dash = 7, gap = 5, left = dash;
            boolean on = true;
            for (List<org.joml.Vector2f> line : lines) {
                List<org.joml.Vector2f> piece = new ArrayList<>();
                for (int i = 0; i + 1 < line.size(); i++) {
                    org.joml.Vector2f a = line.get(i), b = line.get(i + 1);
                    float length = a.distance(b), done = 0;
                    if (on && piece.isEmpty()) piece.add(a);
                    while (length - done > left) {
                        done += left;
                        org.joml.Vector2f at = new org.joml.Vector2f(a).lerp(b, done / length);
                        if (on) { piece.add(at); polyline(ctx, piece, color, width); piece = new ArrayList<>(); } else piece.add(at);
                        on = !on;
                        left = on ? dash : gap;
                    }
                    left -= length - done;
                    if (on) piece.add(b);
                }
                polyline(ctx, piece, color, width);
            }
        }

        private void curve(CanvasRenderContext ctx, float[] c, int color, float width) {
            Path2D p = Path2D.create().tolerance(0.5f).moveTo(c[0], c[1]).cubicTo(c[2], c[3], c[4], c[5], c[6], c[7]);
            ShapeNode.of(p).stroke(Stroke.of(color, width).cap(Stroke.Cap.ROUND)).render(ctx);
        }

        private void polyline(CanvasRenderContext ctx, List<org.joml.Vector2f> poly, int color, float width) {
            if (poly.size() < 2) return;
            Path2D p = Path2D.create().tolerance(0.5f).moveTo(poly.get(0).x, poly.get(0).y);
            for (int i = 1; i < poly.size(); i++) p.lineTo(poly.get(i).x, poly.get(i).y);
            ShapeNode.of(p).stroke(Stroke.of(color, width).cap(Stroke.Cap.ROUND).join(Stroke.Join.ROUND)).render(ctx);
        }
    }
}
