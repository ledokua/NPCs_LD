package net.ledok.npcsld.dialog.runtime;

import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.Edge;
import net.ledok.npcsld.dialog.PortDef;
import net.ledok.npcsld.dialog.node.ConditionNode;
import net.ledok.npcsld.dialog.node.GateNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Evaluates a value ({@link PortDef.Kind#BOOL}) wire outside a conversation session. Handles condition and
 * gate nodes within one graph; group boundaries are a session feature and read false here.
 */
public final class BoolEval {
    private static final int MAX_DEPTH = 32;
    /** Nodes looked at for one value. Gates wired in a circle double the work with every round, long before the depth ends it. */
    static final int MAX_STEPS = 2048;

    private BoolEval() {}

    /**
     * The value arriving at {@code node}'s boolean input {@code port}, for this context.
     *
     * @param dflt what to return when nothing is wired there.
     */
    public static boolean input(DialogGraph graph, String nodeId, String port, DialogContext ctx, boolean dflt) {
        List<Edge> in = graph.incoming(nodeId, port);
        if (in.isEmpty()) return dflt;
        int[] stepsLeft = { MAX_STEPS };
        for (Edge e : in) {
            if (!eval(graph, graph.node(e.fromNode()), ctx, 0, stepsLeft)) return false; // several wires: all must pass
        }
        return true;
    }

    public static boolean eval(DialogGraph graph, @Nullable GraphNode node, DialogContext ctx, int depth) {
        return eval(graph, node, ctx, depth, new int[] { MAX_STEPS });
    }

    private static boolean eval(DialogGraph graph, @Nullable GraphNode node, DialogContext ctx, int depth, int[] stepsLeft) {
        if (node == null || depth > MAX_DEPTH || stepsLeft[0]-- <= 0) return false;
        return switch (node) {
            case ConditionNode c -> c.condition().test(ctx);
            case GateNode g -> {
                List<Edge> inputs = graph.incoming(g.id(), PortDef.INPUTS);
                boolean[] values = new boolean[inputs.size()];
                for (int i = 0; i < values.length; i++) {
                    values[i] = eval(graph, graph.node(inputs.get(i).fromNode()), ctx, depth + 1, stepsLeft);
                }
                yield values.length > 0 && g.mode().combine(values);
            }
            default -> false;
        };
    }
}
