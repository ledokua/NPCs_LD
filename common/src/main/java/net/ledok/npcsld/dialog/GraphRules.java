package net.ledok.npcsld.dialog;

import net.ledok.npcsld.dialog.node.ConditionNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GateNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.node.InputPinNode;
import net.ledok.npcsld.dialog.node.NodeType;
import net.ledok.npcsld.dialog.node.NodeTypes;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.ledok.npcsld.dialog.node.OutputPinNode;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/** Connection rules shared by the validator and the editor (port glow, add-node menus). */
public final class GraphRules {
    private GraphRules() {}

    /** Groups can nest; deeper than this we stop resolving and treat the far side as unknown. */
    private static final int MAX_RESOLVE_DEPTH = 16;

    public static Optional<PortDef> port(NodeType<?> type, String name, PortDef.Direction dir) {
        return type.ports().stream().filter(p -> p.name().equals(name) && p.dir() == dir).findFirst();
    }

    /** What an output port effectively is, once groups and pins are looked through. */
    private enum Feed { OPTIONS, BRANCH, NEUTRAL, PLAIN }
    /** What an input port effectively reaches, once groups and pins are looked through. */
    private enum Dest { OPTION, GATEWAY, NEUTRAL, PLAIN }

    /**
     * Why an edge {@code from.fromPort → to.toPort} would be invalid, or null when it is fine. Assumes both
     * ports exist with the right directions. Groups are middlemen, not endpoints: an edge into a group port is
     * judged by what the matching pin feeds inside the group (and vice versa for edges out of one), so wiring
     * a dialog's options through a group to its option nodes is as legal as wiring them directly. A pin whose
     * far side lives one nesting level up resolves to "unknown" and is left alone — the level that can see
     * both endpoints of that hop checks it.
     */
    public static @Nullable String linkProblem(GraphNode from, PortDef fromPort, GraphNode to, PortDef toPort) {
        if (fromPort.kind() != toPort.kind()) return "port kind mismatch (" + fromPort.kind() + " → " + toPort.kind() + ")";
        Set<Feed> feeds = feeds(from, fromPort.name(), 0);
        Set<Dest> dests = dests(to, toPort.name(), 0);
        if (dests.contains(Dest.OPTION) && feeds.contains(Feed.PLAIN)) {
            return "options may only be connected from a dialog's 'options' port or a condition/gate branch";
        }
        if (feeds.contains(Feed.OPTIONS) && dests.contains(Dest.PLAIN)) {
            return "'options' port must connect to option, condition or gate nodes";
        }
        return null;
    }

    /**
     * Type-only variant for the add-node menu, where the candidate node does not exist yet. A group or pin
     * candidate has no sub-graph to look through, so it counts as unknown and connects freely; the real edge
     * is re-checked node-against-node by the validator once it exists.
     */
    public static @Nullable String linkProblem(NodeType<?> from, PortDef fromPort, NodeType<?> to, PortDef toPort) {
        if (fromPort.kind() != toPort.kind()) return "port kind mismatch (" + fromPort.kind() + " → " + toPort.kind() + ")";
        boolean fromOptions = from == NodeTypes.DIALOG && fromPort.name().equals(PortDef.OPTIONS);
        boolean fromBranch = (from == NodeTypes.CONDITION || from == NodeTypes.GATE)
                && (fromPort.name().equals(PortDef.TRUE) || fromPort.name().equals(PortDef.FALSE));
        boolean fromNeutral = from == NodeTypes.GROUP || from == NodeTypes.INPUT;
        boolean toNeutral = to == NodeTypes.GROUP || to == NodeTypes.OUTPUT;
        if (to == NodeTypes.OPTION && !fromOptions && !fromBranch && !fromNeutral) {
            return "options may only be connected from a dialog's 'options' port or a condition/gate branch";
        }
        if (fromOptions && !toNeutral && !(to == NodeTypes.OPTION || to == NodeTypes.CONDITION || to == NodeTypes.GATE)) {
            return "'options' port must connect to option, condition or gate nodes";
        }
        return null;
    }

    /** Classify {@code node.portName} as an option feeder, seen through group output pins. */
    private static Set<Feed> feeds(@Nullable GraphNode node, String portName, int depth) {
        if (node == null || depth > MAX_RESOLVE_DEPTH) return EnumSet.of(Feed.NEUTRAL);
        if (node instanceof DialogNode && portName.equals(PortDef.OPTIONS)) return EnumSet.of(Feed.OPTIONS);
        if ((node instanceof ConditionNode || node instanceof GateNode)
                && (portName.equals(PortDef.TRUE) || portName.equals(PortDef.FALSE))) return EnumSet.of(Feed.BRANCH);
        // The pin's far side is an edge in the surrounding graph — this level cannot see it.
        if (node instanceof InputPinNode) return EnumSet.of(Feed.NEUTRAL);
        if (node instanceof GroupNode group) {
            // The port is the output pin's id; what it carries is whatever feeds the pin inside.
            Set<Feed> out = EnumSet.noneOf(Feed.class);
            for (Edge e : group.graph().edges()) {
                if (!e.toNode().equals(portName)) continue;
                out.addAll(feeds(group.graph().node(e.fromNode()), e.fromPort(), depth + 1));
            }
            return out.isEmpty() ? EnumSet.of(Feed.NEUTRAL) : out;
        }
        return EnumSet.of(Feed.PLAIN);
    }

    /** Classify what {@code node.portName} reaches, seen through group input pins. */
    private static Set<Dest> dests(@Nullable GraphNode node, String portName, int depth) {
        if (node == null || depth > MAX_RESOLVE_DEPTH) return EnumSet.of(Dest.NEUTRAL);
        if (node instanceof OptionNode) return EnumSet.of(Dest.OPTION);
        if (node instanceof ConditionNode || node instanceof GateNode) return EnumSet.of(Dest.GATEWAY);
        // The pin's far side is an edge in the surrounding graph — this level cannot see it.
        if (node instanceof OutputPinNode) return EnumSet.of(Dest.NEUTRAL);
        if (node instanceof GroupNode group) {
            // The port is the input pin's id; flow continues at whatever the pin feeds inside.
            Set<Dest> out = EnumSet.noneOf(Dest.class);
            for (Edge e : group.graph().edges()) {
                if (!e.fromNode().equals(portName)) continue;
                out.addAll(dests(group.graph().node(e.toNode()), e.toPort(), depth + 1));
            }
            return out.isEmpty() ? EnumSet.of(Dest.NEUTRAL) : out;
        }
        return EnumSet.of(Dest.PLAIN);
    }

    /** May the Entry box wire into this port of this node type? */
    public static boolean entryAllowed(NodeType<?> to, PortDef toPort) {
        if (to == NodeTypes.OPTION || to == NodeTypes.INPUT || to == NodeTypes.OUTPUT) return false;
        if (toPort.kind() != PortDef.Kind.FLOW || toPort.dir() != PortDef.Direction.IN) return false;
        // A group's ports are named after its pins; the conversation enters through the topmost input pin.
        // A merge's are in1..inN, so it has no port called "in" to match on either.
        return to == NodeTypes.GROUP || to == NodeTypes.MERGE || toPort.name().equals(PortDef.IN);
    }
}
