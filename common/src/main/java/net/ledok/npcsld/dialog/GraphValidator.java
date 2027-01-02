package net.ledok.npcsld.dialog;

import net.ledok.npcsld.dialog.node.ActionNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.node.InputPinNode;
import net.ledok.npcsld.dialog.node.OutputPinNode;
import net.ledok.npcsld.dialog.node.NodeTypes;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.ledok.npcsld.dialog.node.GateNode;
import net.ledok.npcsld.dialog.node.ConditionNode;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Structural checks on a graph. Produces problems the editor shows as badges and the loader logs.
 * Never throws; a graph with errors still loads so it can be fixed in-game, but the editor refuses to
 * save one (see {@code EditorServer}).
 */
public final class GraphValidator {
    public enum Severity { ERROR, WARNING }

    /**
     * @param nodeId the offending node, or null for graph-level problems.
     * @param path   group nesting path ("" at top level, "quest/part2" inside groups).
     */
    public record Problem(Severity severity, @Nullable String nodeId, String path, String message) {
        @Override
        public String toString() {
            String where = nodeId == null ? "" : " [" + (path.isEmpty() ? "" : path + "/") + nodeId + "]";
            return severity + where + ": " + message;
        }
    }

    /**
     * @param maxGrantablePermission permission level the NPC (or its owner) can grant to commands; actions above
     *                               it are flagged. Pass 4 to skip the check.
     */
    public static List<Problem> validate(DialogGraph graph, int maxGrantablePermission) {
        return validate(graph, maxGrantablePermission, true);
    }

    /**
     * @param checkItemTags false while item tags are not bound yet: a datapack load validates before the tags loading
     *                      with it are bound, so {@code {item:#tag}} is left unjudged (see
     *                      {@link DialogManager#onTagsLoaded}).
     */
    public static List<Problem> validate(DialogGraph graph, int maxGrantablePermission, boolean checkItemTags) {
        List<Problem> out = new ArrayList<>();
        validate(graph, "", true, maxGrantablePermission, checkItemTags, out);
        return out;
    }

    public static List<Problem> validate(DialogGraph graph) {
        return validate(graph, 4);
    }

    public static boolean hasErrors(List<Problem> problems) {
        return problems.stream().anyMatch(p -> p.severity() == Severity.ERROR);
    }

    /** {@code out3} → 2; anything unparseable → -1. */
    private static int slotIndex(String port) {
        try { return Integer.parseInt(port.substring(3)) - 1; } catch (NumberFormatException e) { return -1; }
    }

    /** Placeholder and Markdown mistakes in one text, judged for where it is shown. */
    private static void textProblems(net.minecraft.network.chat.Component text, net.ledok.npcsld.util.PlaceholderArgs.Surface surface,
                                     boolean checkTags, String nodeId, String path, List<Problem> out) {
        for (String problem : net.ledok.npcsld.util.ItemPlaceholders.problems(text, checkTags, surface)) {
            out.add(new Problem(Severity.WARNING, nodeId, path, problem));
        }
        for (String problem : net.ledok.npcsld.util.ImagePlaceholders.problems(text, surface)) {
            out.add(new Problem(Severity.WARNING, nodeId, path, problem));
        }
        for (var kind : net.ledok.npcsld.util.HeadPlaceholders.Kind.values()) {
            for (String problem : net.ledok.npcsld.util.HeadPlaceholders.problems(text, surface, kind)) {
                out.add(new Problem(Severity.WARNING, nodeId, path, problem));
            }
        }
        for (String problem : net.ledok.vectorlib.text.MarkdownText.problems(text, surface.sizeProblem())) {
            out.add(new Problem(Severity.WARNING, nodeId, path, problem));
        }
    }

    /** Whether a gate's value comes, through other gates, from itself. */
    private static boolean feedsItself(DialogGraph g, String gate) {
        Set<String> seen = new HashSet<>();
        Deque<String> todo = new ArrayDeque<>(List.of(gate));
        while (!todo.isEmpty()) {
            for (Edge e : g.incoming(todo.poll(), PortDef.INPUTS)) {
                if (e.fromNode().equals(gate)) return true;
                GraphNode from = g.node(e.fromNode());
                if (from != null && from.type() == NodeTypes.GATE && seen.add(from.id())) todo.add(from.id());
            }
        }
        return false;
    }

    private static void validate(DialogGraph g, String path, boolean root, int maxPerm, boolean checkTags, List<Problem> out) {
        Map<String, GraphNode> nodes = g.nodes();

        if (nodes.isEmpty()) {
            out.add(new Problem(Severity.ERROR, null, path, "graph has no nodes"));
            return;
        }
        if (root) {
            if (g.entries().isEmpty()) {
                out.add(new Problem(Severity.ERROR, null, path, "graph has no entry edges"));
            }
            for (EntryEdge e : g.entries()) {
                if (!nodes.containsKey(e.target())) {
                    out.add(new Problem(Severity.ERROR, null, path, "entry edge targets unknown node '" + e.target() + "'"));
                }
            }
            for (EntryEdge e : g.entries()) {
                GraphNode t = nodes.get(e.target());
                if (t != null && t.ports().stream().noneMatch(p -> p.dir() == PortDef.Direction.IN && GraphRules.entryAllowed(t.type(), p))) {
                    out.add(new Problem(Severity.ERROR, t.id(), path, "entry cannot start at " + t.describe()));
                }
            }
        } else if (nodes.values().stream().noneMatch(n -> n instanceof InputPinNode || n instanceof OutputPinNode)) {
            out.add(new Problem(Severity.WARNING, null, path, "group has no pins — it cannot be connected to anything"));
        }

        // Edges: endpoints, ports, kinds, multiplicity.
        Set<String> singleOutUsed = new HashSet<>();
        Set<String> singleInUsed = new HashSet<>();
        for (Edge e : g.edges()) {
            GraphNode from = nodes.get(e.fromNode()), to = nodes.get(e.toNode());
            if (from == null) { out.add(new Problem(Severity.ERROR, null, path, "edge from unknown node '" + e.fromNode() + "'")); continue; }
            if (to == null) { out.add(new Problem(Severity.ERROR, e.fromNode(), path, "edge to unknown node '" + e.toNode() + "'")); continue; }
            Optional<PortDef> fp = from.port(e.fromPort(), PortDef.Direction.OUT);
            Optional<PortDef> tp = to.port(e.toPort(), PortDef.Direction.IN);
            if (fp.isEmpty()) { out.add(new Problem(Severity.ERROR, from.id(), path, "no output port '" + e.fromPort() + "' on " + from.describe())); continue; }
            if (tp.isEmpty()) { out.add(new Problem(Severity.ERROR, to.id(), path, "no input port '" + e.toPort() + "' on " + to.describe())); continue; }
            String bad = GraphRules.linkProblem(from, fp.get(), to, tp.get());
            if (bad != null) out.add(new Problem(Severity.ERROR, from.id(), path, from.id() + "." + e.fromPort() + " → " + to.id() + "." + e.toPort() + ": " + bad));
            if (!fp.get().multi() && !singleOutUsed.add(from.id() + "." + e.fromPort())) {
                out.add(new Problem(Severity.ERROR, from.id(), path, "output '" + e.fromPort() + "' has more than one edge"));
            }
            if (!tp.get().multi() && !singleInUsed.add(to.id() + "." + e.toPort())) {
                out.add(new Problem(Severity.ERROR, to.id(), path, "input '" + e.toPort() + "' has more than one edge"));
            }
        }

        // Per-node checks.
        for (GraphNode n : nodes.values()) {
            net.ledok.npcsld.quest.QuestChecks.node(g, n, (severity, message) -> out.add(new Problem(severity, n.id(), path, message)));
            // Where a text is shown decides what a sized placeholder does: a line of its own in wrapped dialog text, inline
            // in one-line text, nothing in vanilla chat (where items become names and images cannot show at all).
            var wrapped = net.ledok.npcsld.util.PlaceholderArgs.Surface.BLOCKS;
            var oneLine = net.ledok.npcsld.util.PlaceholderArgs.Surface.LINE;
            if (n instanceof DialogNode d) {
                textProblems(d.text(), wrapped, checkTags, n.id(), path, out);
                if (d.speaker().isPresent()) textProblems(d.speaker().get(), oneLine, checkTags, n.id(), path, out);
            }
            if (n instanceof OptionNode o) textProblems(o.text(), oneLine, checkTags, n.id(), path, out);
            if (n instanceof net.ledok.npcsld.dialog.node.BubbleNode b) textProblems(b.text(), wrapped, checkTags, n.id(), path, out);
            if (n instanceof net.ledok.npcsld.dialog.node.WaitForNode w && !w.progressLabel().isEmpty()) {
                textProblems(w.progressLabelText(), oneLine, checkTags, n.id(), path, out);
            }
            if (n instanceof ActionNode a) {
                for (var action : a.actions()) {
                    if (action instanceof net.ledok.npcsld.dialog.action.MessageAction m) {
                        textProblems(m.text(), net.ledok.npcsld.util.PlaceholderArgs.Surface.CHAT, checkTags, n.id(), path, out);
                    }
                }
            }
            if (n instanceof OptionNode && g.incoming(n.id(), PortDef.IN).isEmpty()) {
                out.add(new Problem(Severity.WARNING, n.id(), path, "option is not attached to any dialog"));
            }
            if (n instanceof OptionNode && g.outgoing(n.id(), PortDef.NEXT).isEmpty()) {
                out.add(new Problem(Severity.WARNING, n.id(), path, "option leads nowhere (conversation will end)"));
            }
            if (n instanceof DialogNode d && d.autoContinue() > 0) {
                if (!g.outgoing(d.id(), PortDef.OPTIONS).isEmpty()) {
                    out.add(new Problem(Severity.WARNING, n.id(), path,
                            "auto-continue only fires while no option can be picked, so it will not run here"));
                } else if (g.outgoing(d.id(), PortDef.NEXT).isEmpty()) {
                    out.add(new Problem(Severity.WARNING, n.id(), path,
                            "auto-continue has nowhere to go (next is not wired) — it will end the conversation"));
                }
            }
            if (n instanceof net.ledok.npcsld.dialog.node.WaitForNode wf) {
                boolean successWired = !g.outgoing(wf.id(), PortDef.SUCCESS).isEmpty();
                boolean timeoutWired = !g.outgoing(wf.id(), PortDef.TIMEOUT).isEmpty();
                if (!successWired) {
                    out.add(new Problem(Severity.WARNING, n.id(), path, "wait-for has no 'success' wired — passing the condition ends the conversation"));
                }
                if (wf.timeoutTicks() > 0 && !timeoutWired) {
                    out.add(new Problem(Severity.WARNING, n.id(), path, "wait-for has no 'timeout' wired — running out of time ends the conversation"));
                }
                if (wf.conditions().isEmpty()) {
                    out.add(new Problem(Severity.WARNING, n.id(), path, "wait-for has no conditions — it can only run out of time"));
                }
                if (wf.conditions().stream().filter(c -> c instanceof net.ledok.npcsld.dialog.condition.ClientCondition).count() > 1) {
                    out.add(new Problem(Severity.ERROR, n.id(), path,
                            "only one client-reported condition (key / screen) works per wait-for — the client watches the first; the others never pass"));
                }
            }
            if (n instanceof ConditionNode c && c.condition() instanceof net.ledok.npcsld.dialog.condition.ClientCondition) {
                out.add(new Problem(Severity.WARNING, n.id(), path,
                        "this condition is reported by the client and only works inside a Wait For node — here it is always false"));
            }
            if (n instanceof ConditionNode c && c.condition() instanceof net.ledok.npcsld.dialog.condition.WaitOnlyCondition) {
                out.add(new Problem(Severity.WARNING, n.id(), path,
                        "this condition counts events and only works inside a Wait For node — here it is always false"));
            }
            if (n instanceof DialogNode d && d.presentation().filter("pinned"::equals).isPresent()) {
                if (!g.outgoing(d.id(), PortDef.OPTIONS).isEmpty()) {
                    out.add(new Problem(Severity.WARNING, n.id(), path, "a pinned line cannot show options — nothing on it can be clicked"));
                }
                // Without auto-continue a pinned line flows straight on in the same walk — good for a
                // wait_for behind it, but a second line in that walk can never be shown.
                if (d.autoContinue() <= 0 && g.outgoing(d.id(), PortDef.NEXT).stream()
                        .anyMatch(e -> nodes.get(e.toNode()) instanceof DialogNode)) {
                    out.add(new Problem(Severity.WARNING, n.id(), path,
                            "a pinned line without auto-continue flows on immediately, and only one line shows per walk — "
                                    + "give this line auto-continue to pace to the next one"));
                }
            }
            if (n instanceof net.ledok.npcsld.dialog.node.SplitNode sp) {
                int wired = 0, presenting = 0;
                for (int pi = 0; pi <= sp.exits(); pi++) {
                    for (Edge e : g.outgoing(sp.id(), net.ledok.npcsld.dialog.node.SplitNode.portName(pi))) {
                        wired++;
                        if (nodes.get(e.toNode()) instanceof DialogNode) presenting++;
                    }
                }
                if (wired == 0) {
                    out.add(new Problem(Severity.WARNING, n.id(), path, "split has no exits wired"));
                } else if (presenting > 1) {
                    out.add(new Problem(Severity.WARNING, n.id(), path,
                            "split has " + presenting + " exits leading straight to a line, but only the first can be shown"));
                }
            }
            if (n instanceof net.ledok.npcsld.dialog.node.RandomNode rn) {
                for (Edge e : g.outgoing(rn.id())) {
                    if (e.fromPort().startsWith("out") && rn.weights().size() < slotIndex(e.fromPort()) + 1) {
                        out.add(new Problem(Severity.WARNING, n.id(), path, "output '" + e.fromPort() + "' is wired but 'weights' has only "
                                + rn.weights().size() + " entries — it counts as weight 1"));
                    }
                }
            }
            if (n instanceof net.ledok.npcsld.dialog.node.MergeNode mg) {
                int wired = 0;
                for (int pi = 0; pi <= mg.inputs(); pi++) {
                    wired += g.incoming(mg.id(), net.ledok.npcsld.dialog.node.MergeNode.portName(pi)).size();
                }
                if (wired == 0) {
                    out.add(new Problem(Severity.WARNING, n.id(), path, "merge has nothing wired into it"));
                }
                if (g.outgoing(mg.id(), PortDef.NEXT).isEmpty()) {
                    out.add(new Problem(Severity.WARNING, n.id(), path, "merge leads nowhere (next is not wired)"));
                }
            }
            if (n instanceof ActionNode a) {
                int need = a.requiredPermissionLevel();
                if (need > maxPerm) {
                    out.add(new Problem(Severity.ERROR, n.id(), path, "action needs permission level " + need + " but only " + maxPerm + " can be granted"));
                }
            }
            if (n.type() == NodeTypes.GATE && g.incoming(n.id(), PortDef.INPUTS).isEmpty()) {
                out.add(new Problem(Severity.WARNING, n.id(), path, "gate has no inputs"));
            }
            if (n.type() == NodeTypes.GATE && feedsItself(g, n.id())) {
                out.add(new Problem(Severity.ERROR, n.id(), path, "gate waits for its own value, by way of other gates — it can never be worked out"));
            }
            if (n instanceof net.ledok.npcsld.dialog.node.PassiveEntryNode p) {
                if (!root) {
                    out.add(new Problem(Severity.WARNING, n.id(), path, "passive entry only starts an idle loop in the top-level graph"));
                } else if (g.outgoing(p.id(), PortDef.NEXT).isEmpty()) {
                    out.add(new Problem(Severity.WARNING, n.id(), path, "passive entry leads nowhere (no idle loop)"));
                }
                if (nodes.values().stream().filter(x -> x instanceof net.ledok.npcsld.dialog.node.PassiveEntryNode).count() > 1) {
                    out.add(new Problem(Severity.WARNING, n.id(), path, "only one passive entry runs; the others are ignored"));
                }
            }
            if (root && (n instanceof InputPinNode || n instanceof OutputPinNode)) {
                out.add(new Problem(Severity.WARNING, n.id(), path, "input/output pins only have an effect inside a group"));
            }
            if (n instanceof GroupNode grp) {
                validate(grp.graph(), path.isEmpty() ? n.id() : path + "/" + n.id(), false, maxPerm, checkTags, out);
            }
        }

        // Reachability over flow edges: from the entries at root, from the flow input pins inside a group.
        Set<String> reached = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        if (root) {
            for (EntryEdge e : g.entries()) if (nodes.containsKey(e.target())) queue.add(e.target());
            // The idle loop is a second, equally valid start: everything it reaches counts as reached.
            for (GraphNode n : nodes.values()) if (n instanceof net.ledok.npcsld.dialog.node.PassiveEntryNode) queue.add(n.id());
        }
        else for (GraphNode n : nodes.values()) if (n instanceof InputPinNode p && p.kind() == PortDef.Kind.FLOW) queue.add(n.id());
        while (!queue.isEmpty()) {
            String id = queue.poll();
            if (!reached.add(id)) continue;
            for (Edge e : g.outgoing(id)) {
                GraphNode from = nodes.get(e.fromNode());
                if (from != null && from.port(e.fromPort(), PortDef.Direction.OUT).map(p -> p.kind() == PortDef.Kind.FLOW).orElse(false)) {
                    queue.add(e.toNode());
                }
            }
        }
        for (GraphNode n : nodes.values()) {
            // Value plumbing is exempt from flow reachability: anything whose output edges carry booleans,
            // and boolean pins on either side of a group boundary.
            boolean feedsValue = g.outgoing(n.id()).stream().anyMatch(e ->
                    n.port(e.fromPort(), PortDef.Direction.OUT).map(p -> p.kind() == PortDef.Kind.BOOL).orElse(false));
            boolean boolPin = (n instanceof InputPinNode ip && ip.kind() == PortDef.Kind.BOOL)
                    || (n instanceof OutputPinNode op && op.kind() == PortDef.Kind.BOOL);
            boolean noteOnly = n instanceof net.ledok.npcsld.dialog.node.NoteNode;
            if (!reached.contains(n.id()) && !feedsValue && !boolPin && !noteOnly) {
                out.add(new Problem(Severity.WARNING, n.id(), path, "unreachable from any entry edge"));
            }
        }
    }
}
