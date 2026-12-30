package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.GraphValidator;
import net.ledok.npcsld.dialog.PortDef;
import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.action.ActionTypes;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.ledok.npcsld.dialog.node.ActionNode;
import net.ledok.npcsld.dialog.node.ConditionNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GateNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.widget.Widget;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * One graph node on the canvas: colored header with the type + id, a body summary, and port dots
 * (inputs left, outputs right). Drag the header to move; click to select.
 */
public final class NodeWidget extends Widget {
    public static final float WIDTH = 150, HEADER = 14, ROW = 14, PAD = 6;

    private final GraphView view;
    private final GraphNode node;
    private final List<PortWidget> ports = new ArrayList<>();
    private final List<GraphValidator.Problem> problems;
    private boolean selected;
    private boolean dragging;
    private float dragStartX, dragStartY;

    public NodeWidget(GraphView view, GraphNode node, List<GraphValidator.Problem> problems) {
        super(node instanceof net.ledok.npcsld.dialog.node.InputPinNode
                || node instanceof net.ledok.npcsld.dialog.node.OutputPinNode ? 96 : WIDTH, 40);
        this.view = view;
        this.node = node;
        this.problems = problems;
        transform.translate(node.pos().x(), node.pos().y());
        this.height = computeHeight();
        refresh(); // ports must exist before the first draw (auto-connect after add)
    }

    public GraphNode node() { return node; }
    public boolean isSelected() { return selected; }
    public void selected(boolean s) { if (s != selected) { selected = s; refresh(); } }
    public List<PortWidget> ports() { return ports; }

    private List<PortDef> inputs() { return node.ports().stream().filter(p -> p.dir() == PortDef.Direction.IN).toList(); }
    private List<PortDef> outputs() { return node.ports().stream().filter(p -> p.dir() == PortDef.Direction.OUT).toList(); }

    private float computeHeight() {
        int rows = Math.max(inputs().size(), outputs().size());
        float body = PAD;
        for (String line : summaryLines()) {
            body += Math.max(9, TextNode.of(Component.literal(line)).scale(0.75f).maxWidth((int) (width - 2 * PAD - 20)).height(Minecraft.getInstance().font) + 1);
        }
        return HEADER + Math.max(rows * ROW, body) + PAD;
    }

    /** Centre of the port an entry wire lands on: the node's first flow input (groups: their topmost pin). */
    public float[] entryPortCenter() {
        PortDef p = node.ports().stream()
                .filter(q -> q.dir() == PortDef.Direction.IN && q.kind() == PortDef.Kind.FLOW).findFirst().orElse(null);
        return p == null ? new float[] { 0, HEADER + ROW / 2 } : portCenter(p);
    }

    /** Position (local) of a port's centre. */
    public float[] portCenter(PortDef port) {
        List<PortDef> list = port.dir() == PortDef.Direction.IN ? inputs() : outputs();
        int i = list.indexOf(port);
        float y = HEADER + PAD / 2 + i * ROW + ROW / 2;
        float x = port.dir() == PortDef.Direction.IN ? 0 : width;
        return new float[] { x, y };
    }

    private List<String> summaryLines() {
        List<String> lines = new ArrayList<>();
        switch (node) {
            case DialogNode d -> {
                if (d.speaker().isPresent()) lines.add("§e" + d.speaker().get().getString());
                lines.add(clip(d.text().getString(), 24));
                d.style().ifPresent(s -> lines.add("§7style " + s.getPath()));
                if (d.priority() != 0) lines.add("§7priority " + d.priority());
                if (d.autoContinue() > 0) lines.add("§7continues after " + d.autoContinue() + "t");
                d.highlight().ifPresent(h -> lines.add("§6✦ " + clip(h, 22)));
            }
            case OptionNode o -> {
                lines.add(clip(o.text().getString(), 24));
                if (o.lockMode() == OptionNode.LockMode.DISABLE) lines.add("§7locked: show disabled");
            }
            case ConditionNode c -> lines.add("§7" + typeName(ConditionTypes.REGISTRY.idOf(c.condition().type()).getPath()));
            case ActionNode a -> {
                if (a.entries().isEmpty()) lines.add("§8(no actions)");
                for (ActionNode.Entry e : a.entries()) lines.add("§7" + e.label());
                if (a.requiredPermissionLevel() > 0) lines.add("§cperm " + a.requiredPermissionLevel());
            }
            case GateNode g -> lines.add("§7" + g.mode().name());
            case net.ledok.npcsld.dialog.node.WaitNode w ->
                    lines.add(String.format(java.util.Locale.ROOT, "§7%d ticks (~%.1fs)", w.ticks(), w.ticks() / 20f));
            case net.ledok.npcsld.dialog.node.WaitForNode wf -> {
                var conds = wf.conditions();
                if (conds.isEmpty()) {
                    lines.add("§8(no conditions)");
                } else if (conds.size() == 1) {
                    lines.add("§7until " + typeName(ConditionTypes.REGISTRY.idOf(conds.get(0).type()).getPath()));
                } else {
                    // Same shape as the Action node's list: every entry on its own row.
                    lines.add("§7until " + (wf.mode() == net.ledok.npcsld.dialog.node.WaitForNode.Mode.ALL ? "all of:" : "any of:"));
                    for (var c : conds) lines.add("§7· " + typeName(ConditionTypes.REGISTRY.idOf(c.type()).getPath()));
                }
                lines.add(wf.timeoutTicks() > 0
                        ? String.format(java.util.Locale.ROOT, "§7timeout ~%.1fs", wf.timeoutTicks() / 20f)
                        : "§7no timeout");
            }
            case net.ledok.npcsld.dialog.node.RandomNode r -> {
                StringBuilder b = new StringBuilder("§7weights:");
                for (double wgt : r.weights()) b.append(' ').append(wgt == Math.rint(wgt) ? String.valueOf((int) wgt) : String.valueOf(wgt));
                lines.add(b.toString());
            }
            case net.ledok.npcsld.dialog.node.SplitNode sp -> lines.add("§7runs all " + sp.exits() + " exits");
            case net.ledok.npcsld.dialog.node.MergeNode mg -> lines.add("§7" + mg.inputs() + " wires in, one out");
            case net.ledok.npcsld.dialog.node.NoteNode nn -> {
                for (String line : nn.text().split("\\\\n|\n")) lines.add("§e" + line);
            }
            case net.ledok.npcsld.dialog.node.BubbleNode b -> {
                lines.add(clip(b.text().getString(), 24));
                String secs = String.format(java.util.Locale.ROOT, "%.1f", b.effectiveDuration() / 20f);
                lines.add("§7" + secs + "s" + (b.duration() == 0 ? " (auto)" : "") + " · " + (int) b.range() + " blocks");
            }
            case net.ledok.npcsld.dialog.node.PassiveEntryNode p ->
                    lines.add(String.format(java.util.Locale.ROOT, "§7idle loop · restart %.1fs", p.restartDelay() / 20f));
            case net.ledok.npcsld.dialog.node.QuestStartNode q -> {
                lines.add("§e" + clip(q.about().title().getString(), 24));
                lines.add("§7" + q.quest() + " · step 1");
                stage(lines, q.stage());
                if (q.rules().timeLimit() > 0) lines.add("§7time: " + QuestFields.duration(q.rules().timeLimit()));
                if (!q.rules().after().isEmpty()) lines.add("§7after " + String.join(", ", q.rules().after()));
                if (!q.rules().closes().isEmpty()) lines.add("§7closes " + String.join(", ", q.rules().closes()));
                if (q.rules().repeatAfter() >= 0) lines.add("§7repeats");
            }
            case net.ledok.npcsld.dialog.node.QuestStepNode q -> {
                lines.add("§7" + q.quest() + " · step " + q.step());
                if (!q.stage().text().getString().isBlank()) lines.add(clip(q.stage().text().getString(), 20));
                stage(lines, q.stage());
            }
            case net.ledok.npcsld.dialog.node.QuestEndNode q -> {
                lines.add("§7" + q.quest() + " · ending " + q.outcome());
                regard(lines, q.ending().reputation());
            }
            case net.ledok.npcsld.dialog.node.QuestFailNode q -> {
                lines.add("§7" + q.quest());
                regard(lines, q.reputation());
            }
            case GroupNode grp -> lines.add("§7" + grp.title() + " (" + grp.graph().nodes().size() + " nodes)");
            default -> {}
        }
        for (GraphValidator.Problem p : problems) {
            lines.add((p.severity() == GraphValidator.Severity.ERROR ? "§c✖ " : "§e⚠ ") + p.message());
        }
        return lines;
    }

    private static void stage(List<String> lines, net.ledok.npcsld.quest.QuestStage stage) {
        for (var o : stage.objectives()) {
            lines.add("§7" + (o.optional() ? "○ " : "● ") + clip(net.ledok.npcsld.quest.QuestTexts.of(o).getString(), 19));
        }
    }

    private static void regard(List<String> lines, java.util.Map<net.minecraft.resources.ResourceLocation, Integer> reputation) {
        reputation.forEach((id, n) -> lines.add((n < 0 ? "§c▼ " : "§a▲ ") + clip(QuestLibrary.reputationTitle(id.toString()), 18) + " " + QuestFields.signed(n)));
    }

    private static String typeName(String path) { return path.replace('_', ' '); }

    private static String clip(String s, int n) {
        s = s.replace('\n', ' ');
        return s.length() <= n ? s : s.substring(0, n - 1) + "…";
    }

    @Override
    protected void rebuild() {
        ports.clear();
        int color = NodeFactory.colorOf(node.type());
        int border = selected ? 0xFFFFFFFF : hovered ? 0xFFB0B0B0 : 0xFF202020;
        add(Shapes.roundRect(0, 0, width, height, 3).fill(0xF0303030).stroke(Stroke.of(border, selected ? 1.5f : 1)));
        add(Shapes.roundRect(0, 0, width, HEADER, 3).fill(color));
        add(Shapes.rect(0, HEADER - 3, width, 3).fill(color));
        add(TextNode.of(NodeFactory.labelOf(node.type())).at(PAD, 3).color(0xFF101010).scale(0.9f));
        add(TextNode.of(node.id()).at(width - PAD, 3).align(TextNode.Align.RIGHT).color(0xFF101010).scale(0.8f));
        if (!problems.isEmpty()) {
            boolean err = problems.stream().anyMatch(p -> p.severity() == GraphValidator.Severity.ERROR);
            add(Shapes.circle(width - 4, 0, 5).fill(err ? 0xFFEF476F : 0xFFFFD166).stroke(Stroke.of(0xFF202020, 1)));
            add(TextNode.of("!").at(width - 4, -4).align(TextNode.Align.CENTER).color(0xFF101010).scale(0.9f));
        }

        float y = HEADER + PAD / 2;
        for (String line : summaryLines()) {
            TextNode t = TextNode.of(Component.literal(line)).at(PAD + 10, y + 1).color(0xFFE0E0E0).scale(0.75f).maxWidth((int) (width - 2 * PAD - 20));
            add(t);
            y += Math.max(9, t.height(Minecraft.getInstance().font) + 1);
        }
        for (PortDef p : node.ports()) {
            float[] c = portCenter(p);
            PortWidget pw = new PortWidget(view, node.id(), p);
            // An expandable node's spare port looks like a ⊕: wiring it creates the next slot.
            boolean spare = node instanceof net.ledok.npcsld.dialog.node.ExpandableNode ex
                    && p.name().equals(ex.sparePort());
            pw.plus(spare);
            pw.at(c[0] - PortWidget.SIZE / 2, c[1] - PortWidget.SIZE / 2);
            add(pw);
            ports.add(pw);
            boolean in = p.dir() == PortDef.Direction.IN;
            add(TextNode.of(spare ? "new" : p.name()).at(in ? PAD + 4 : width - PAD - 4, c[1] - 3)
                    .align(in ? TextNode.Align.LEFT : TextNode.Align.RIGHT).color(spare ? 0xFF70C070 : 0xFF909090).scale(0.6f).pickable(false));
        }
    }

    /** Ports extend outside the box; include them for picking. */
    @Override
    public boolean hitTest(float x, float y) {
        return x >= -4 && y >= 0 && x <= width + 4 && y < height;
    }

    @Override
    public boolean onMouseDown(float x, float y, int button) {
        if (view.isWireSticky()) { view.cancelWire(); return true; } // clicking a node body discards a pending wire
        if (button == 0) {
            long now = System.currentTimeMillis();
            if (now - lastClick < 350) { // double-click: groups open, everything else edits
                lastClick = 0;
                if (node instanceof net.ledok.npcsld.dialog.node.GroupNode) view.openGroup(node.id());
                else view.openNode(node.id());
                return true;
            }
            lastClick = now;
            boolean shift = net.minecraft.client.gui.screens.Screen.hasShiftDown();
            // Keep a multi-selection intact when grabbing one of its members; a plain click narrows on release.
            clickOnSelected = !shift && selected;
            if (!clickOnSelected) view.select(this, shift);
            view.bringToFront(this);
            dragging = true;
            dragStartX = transform.x; dragStartY = transform.y;
            view.beginMove();
            return true;
        }
        if (button == 1) {
            view.select(this, false);
            float[] root = localToRoot(x, y);
            view.openNodeMenu(this, root[0], root[1]);
            return true;
        }
        return false;
    }

    @Override
    public void onMouseDrag(float x, float y, float dx, float dy, int button) {
        if (!dragging) return;
        view.moveSelected(dx, dy);
    }

    @Override
    public void onMouseUp(float x, float y, int button) {
        if (!dragging) return;
        dragging = false;
        boolean moved = transform.x != dragStartX || transform.y != dragStartY;
        if (moved) view.commitMove();
        else if (clickOnSelected) view.select(this, false);
        clickOnSelected = false;
    }

    private boolean clickOnSelected;
    private long lastClick;

    @Override
    public Cursor cursor() { return Cursor.MOVE; }


    public NodePos currentPos() { return new NodePos(transform.x, transform.y); }
}
