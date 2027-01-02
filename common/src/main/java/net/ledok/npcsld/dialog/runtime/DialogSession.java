package net.ledok.npcsld.dialog.runtime;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.Edge;
import net.ledok.npcsld.dialog.EntryEdge;
import net.ledok.npcsld.dialog.PortDef;
import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.node.ActionNode;
import net.ledok.npcsld.dialog.node.ConditionNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GateNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.node.InputPinNode;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.ledok.npcsld.dialog.node.OutputPinNode;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.npcsld.util.Placeholders;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Optional;

/**
 * One player's conversation with one NPC (or with no NPC, via {@code /npcs_ld talk}). Server-authoritative:
 * walks the graph, evaluates conditions, executes actions, and only ever sends the client what to display.
 */
public final class DialogSession {
    private static final int MAX_STEPS = 256;
    private static final int MAX_BOOL_DEPTH = 32;
    /** Splits inside splits: bounds recursion, which MAX_STEPS (a per-walk loop guard) does not. */
    private static final int MAX_BRANCH_DEPTH = 16;

    /** A graph being walked; groups push a frame that returns through {@code returnNode}'s output ports. */
    private record Frame(DialogGraph graph, @Nullable String returnNode) {}

    /** A position while walking: the node just arrived at and the input port the edge used (null at starts). */
    private record Hop(String node, @Nullable String viaPort) {}

    /** An option offered to the player; index is its position in the sent list. */
    private record Offered(OptionNode node, boolean enabled) {}

    private final int id;
    /**
     * The player as last resolved — read it through {@link #player()}, never directly. A respawn (death, or
     * leaving the End) hands the connection to a brand-new ServerPlayer and leaves this one removed.
     */
    private ServerPlayer lastPlayer;
    /**
     * Set when a respawn swapped the player in. Dying is not walking away, so a wait's abandon radius stays
     * quiet until the player is back inside it; carried through parking so a relog or restart keeps it.
     */
    private boolean respawnedAway;
    /** The live entity, re-resolved from {@link #npcUuid} when a chunk reload swapped the instance. */
    private @Nullable Entity npc;
    /** Stable identity of the conversation's NPC; what a re-click and a restored session match on. */
    private final @Nullable java.util.UUID npcUuid;
    private final ServerDialogContext ctx;

    private ResourceLocation graphId;
    private final Optional<ResourceLocation> defaultStyle;
    private final Deque<Frame> frames = new ArrayDeque<>();
    private @Nullable DialogNode current;
    private List<Offered> offered = List.of();
    private boolean canContinue;
    /** Bumped for every line sent; a Choose quoting an older one is answering a line we have left. */
    private int viewId;
    /** An answer given while the player was dead: {view id, index}. The client sends it only once, so it is kept for the respawn. */
    private int @Nullable [] answerKept;
    /** The node the walk is at, to name it when something goes wrong there. */
    private @Nullable String walkingAt;
    /** One line and one wait may be claimed per walk; the rest of a Split's branches only run side effects. */
    private boolean lineClaimed;
    private boolean waitClaimed;
    private int branchDepth;
    /** Step budget shared by a whole walk, Split branches included, so branching cannot multiply the work. */
    private int stepsLeft;
    /** Bumped whenever {@link #start()} swaps the graph; a Split loop stops if that happened under it. */
    private int graphGeneration;
    private boolean closed;
    private boolean closeRequested;
    private @Nullable ResourceLocation openRequested;
    /** The player right-clicked the NPC again mid-conversation; read by the talked_again condition. */
    private boolean interactPending;
    /** Where the conversation started (the NPC, or the player for command-opened dialogs). */
    private final net.minecraft.world.phys.Vec3 anchorPos;
    /**
     * Set for a conversation nobody asked for: the quest whose own way on (a step done, a deadline missed) it walks. Its
     * lines keep out of the player's way, and it is never lost to an interruption, since the quest hangs on it.
     */
    private final @Nullable String errand;
    /** The player began it just now: it is no quest's own walk, and not one that was put away and came back. */
    private final boolean fresh;
    /** A quest's walk while the player is in another conversation: things get done, but what there is to say waits. */
    private boolean offstage;
    private final net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> anchorDim;

    DialogSession(int id, ServerPlayer player, @Nullable Entity npc, ResourceLocation graphId, Optional<ResourceLocation> defaultStyle) {
        this.defaultStyle = defaultStyle;
        this.id = id;
        this.lastPlayer = player;
        this.npc = npc;
        this.npcUuid = npc != null ? npc.getUUID() : null;
        this.graphId = graphId;
        this.ctx = new ServerDialogContext(this);
        Entity at = npc != null ? npc : player;
        this.anchorPos = at.position();
        this.anchorDim = at.level().dimension();
        this.errand = null;
        this.fresh = true;
    }

    /** A quest's own walk. @param offstage the player is in another conversation just now */
    DialogSession(int id, ServerPlayer player, @Nullable java.util.UUID npcUuid, ResourceLocation graphId, String quest, boolean offstage) {
        this.id = id;
        this.lastPlayer = player;
        this.npcUuid = npcUuid;
        this.graphId = graphId;
        this.errand = quest;
        this.fresh = false;
        this.offstage = offstage;
        this.ctx = new ServerDialogContext(this);
        this.anchorPos = player.position();
        var home = npcUuid == null ? null : net.ledok.npcsld.quest.Placements.get(player.server).of(npcUuid);
        this.anchorDim = home != null ? home.at().dimension() : player.level().dimension();
        this.defaultStyle = npc() instanceof net.ledok.npcsld.npc.NpcEntity n ? n.data().style() : Optional.empty();
    }

    /** Rebuilds a parked conversation; the caller follows up with {@link #restoreParked}. */
    DialogSession(int id, ServerPlayer player, ParkedSessionsData.Parked parked) {
        this.defaultStyle = parked.style();
        this.id = id;
        this.lastPlayer = player;
        this.npc = null; // resolved lazily by npc() — the NPC's chunk may not even be loaded yet
        this.npcUuid = parked.npc().orElse(null);
        this.graphId = parked.graph();
        this.ctx = new ServerDialogContext(this);
        this.anchorPos = parked.anchorPos();
        this.anchorDim = parked.anchorDim();
        this.respawnedAway = parked.respawnedAway();
        this.fresh = false;
        this.errand = parked.errand().map(e -> e.substring(0, e.lastIndexOf('@'))).orElse(null);
    }

    public int id() { return id; }
    /**
     * The live player. Re-resolved by UUID once the held instance is removed: after a respawn, conditions
     * reading the old one would see the corpse's inventory and death spot until the player relogged. While
     * no replacement is listed (mid-respawn, or already disconnected) the last instance is kept.
     */
    public ServerPlayer player() {
        if (lastPlayer.isRemoved()) {
            ServerPlayer live = lastPlayer.server.getPlayerList().getPlayer(lastPlayer.getUUID());
            if (live != null && live != lastPlayer) {
                lastPlayer = live;
                respawnedAway = true;
            }
        }
        return lastPlayer;
    }

    /** True when {@code entityUuid} is this conversation's NPC — instance changes don't matter. */
    public boolean isNpc(java.util.UUID entityUuid) { return entityUuid.equals(npcUuid); }

    public @Nullable Entity npc() {
        if ((npc == null || npc.isRemoved()) && npcUuid != null) {
            var level = player().serverLevel().getServer().getLevel(anchorDim);
            Entity fresh = level != null ? level.getEntity(npcUuid) : null;
            if (fresh != null && !fresh.isRemoved()) npc = fresh;
        }
        return npc;
    }
    public ResourceLocation graphId() { return graphId; }
    /** The quest this conversation walks by itself, or null for one the player began. */
    public @Nullable String errand() { return errand; }
    /** False for a conversation that goes on by itself: a quest's own walk, or one that comes back after a relog or an interruption. */
    public boolean begunByPlayer() { return fresh; }
    boolean canContinue() { return current != null && canContinue; }
    public int viewId() { return viewId; }
    public boolean isClosed() { return closed; }
    public @Nullable DialogNode currentNode() { return current; }
    public net.minecraft.world.phys.Vec3 anchorPos() { return anchorPos; }
    public net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> anchorDim() { return anchorDim; }
    /** True while parked in a Wait / WaitFor node. */
    public boolean isWaiting() { return waiting != null; }
    public boolean interactPending() { return interactPending; }

    /**
     * The player right-clicked the session's NPC again mid-conversation. It stays pending until a wait_for
     * passes (a talked_again in it is what it satisfied) or the next line is shown (a click aimed at an
     * earlier step must not insta-pass a later wait) — so a click that lands just before its wait arms
     * (auto_continue still pacing the line ahead of it) still counts, instead of racing the walk.
     */
    public void noteReinteract() { interactPending = true; }

    // ---------------------------------------------------------------- client-reported conditions

    /** Bumped per client-watched wait armed; a stale WatchSatisfied names an older one and is ignored. */
    private int watchId;
    private int watchSatisfiedId;

    /** True while the client has reported the currently watched condition as passed. */
    public boolean clientWatchSatisfied() { return watchId != 0 && watchSatisfiedId == watchId; }

    public void handleWatchSatisfied(int id) {
        if (id == watchId) watchSatisfiedId = id;
    }

    /** Ship a {@link net.ledok.npcsld.dialog.condition.ClientCondition} to the client to watch. */
    private void startClientWatch(net.ledok.npcsld.dialog.condition.Condition condition) {
        var json = net.ledok.npcsld.dialog.condition.Condition.CODEC
                .encodeStart(net.ledok.npcsld.dialog.DialogManager.ops(), condition).result();
        if (json.isEmpty()) {
            NpcsLd.LOGGER.warn("Dialog {}: client condition {} does not encode; the wait can only time out",
                    graphId, net.ledok.npcsld.dialog.condition.ConditionTypes.REGISTRY.idOf(condition.type()));
            return;
        }
        watchId++;
        DialogNetwork.INSTANCE.sendToPlayer(player(), new DialogPayloads.WatchCondition(
                id, watchId, net.ledok.npcsld.dialog.DialogManager.GSON.toJson(json.get())));
    }

    // ---------------------------------------------------------------- lifecycle

    /** Start (or restart) at the graph's entry edges. */
    void start() {
        DialogGraph graph = DialogManager.get().graph(graphId);
        if (graph == null) {
            NpcsLd.LOGGER.warn("Dialog {} not found for {}", graphId, player().getGameProfile().getName());
            close();
            return;
        }
        // A fresh walk of this dialog supersedes any parked copy of it: were the copy to resume later,
        // an already-satisfied wait would pass at once and re-run actions the fresh walk handed out.
        ParkedSessionsData.get(player().serverLevel().getServer()).dropGraph(player().getUUID(), graphId);
        graphGeneration++;
        // Everything below points into the graph being abandoned.
        current = null;
        waiting = null;
        interactPending = false;
        frames.clear();
        frames.push(new Frame(graph, null));
        guarded(() -> {
            Optional<String> start = pickStart(graph);
            if (start.isEmpty()) close();
            else run(start.get());
        });
    }

    /**
     * Player picked an option ({@code index}) or pressed continue ({@code -1}) on the line {@code viewId}.
     * <p>
     * The id is what stops a click and a self-continuing timer from both landing and skipping a line: only
     * the answer to the line currently on screen is acted on, and sending the line bumps the id.
     */
    public void choose(int viewId, int index) {
        if (closed || current == null) return;
        if (viewId != this.viewId) return; // answering a line we have already moved past
        if (!player().isAlive()) { // what an answer leads to would be given to somebody who is about to lose it
            answerKept = new int[] { viewId, index };
            return;
        }
        if (index == DialogPayloads.Choose.CONTINUE) {
            if (!canContinue) return;
            DialogNode from = current;
            current = null;
            runFrom(advance(from.id(), PortDef.NEXT));
            return;
        }
        if (index < 0 || index >= offered.size()) return;
        Offered o = offered.get(index);
        // Re-check on the server: the client cannot unlock a disabled option.
        if (!o.enabled()) return;
        guarded(() -> {
            // The line may have stood there for minutes: the money it asks for can be spent since.
            DialogNode line = current;
            if (optionsNow(line).stream().noneMatch(n -> n.enabled() && n.node() == o.node())) {
                lineClaimed = false;
                present(line);
                return;
            }
            current = null;
            runFrom(advance(o.node().id(), PortDef.NEXT));
        });
    }

    /** A condition or an action that fails ends this conversation, and nothing else: not the tick, nor anybody else's. */
    private void guarded(Runnable walk) {
        try {
            walk.run();
        } catch (RuntimeException | LinkageError e) {
            NpcsLd.LOGGER.error("Dialog {} failed for {} at node '{}'; the conversation ends", graphId, lastPlayer.getGameProfile().getName(), walkingAt, e);
            close();
        }
    }

    public void close() {
        if (closed) return;
        closed = true;
        current = null;
        waiting = null;
        if (offstage) return; // nobody ever knew of it
        if (errand != null) ParkedSessionsData.get(player().server).setDirty(); // it may stand there as under way
        if (errand != null && viewId == 0) { // things were done without a word
            DialogSessions.remove(this);
            return;
        }
        DialogNetwork.INSTANCE.sendToPlayer(player(), new DialogPayloads.Close(id));
        DialogSessions.remove(this);
        net.ledok.npcsld.api.DialogEvents.fireEnded(player(), npc, graphId);
    }

    void requestClose() { closeRequested = true; }
    void requestOpen(ResourceLocation dialog) { openRequested = dialog; }

    // ---------------------------------------------------------------- a quest's own walk

    /** Follow {@code port} out of a quest node, wherever in the groups it stands. */
    void startAt(net.ledok.npcsld.quest.QuestIndex.Ref ref, String port) {
        if (!enter(ref.path())) { close(); return; }
        runFrom(advance(ref.node(), port));
    }

    /** Whether the dialogs still have such a node. */
    static boolean has(net.ledok.npcsld.quest.QuestIndex.Ref ref) {
        DialogGraph g = DialogManager.get().graph(ref.graph());
        for (String gid : ref.path()) g = g != null && g.node(gid) instanceof GroupNode grp ? grp.graph() : null;
        return g != null && g.node(ref.node()) != null;
    }

    /** Rebuild the frame stack down to a group; false when the dialog has no such group any more. */
    private boolean enter(List<String> path) {
        DialogGraph g = DialogManager.get().graph(graphId);
        if (g == null) return false;
        frames.clear();
        frames.push(new Frame(g, null));
        for (String gid : path) {
            if (!(g.node(gid) instanceof GroupNode grp)) return false;
            frames.push(new Frame(grp.graph(), gid));
            g = grp.graph();
        }
        return true;
    }

    /** The errand as it is parked: it holds only while the quest is where the walk left it. */
    private Optional<String> parkedErrand() {
        return Optional.ofNullable(errand).map(q -> q + "@" + ctx.flags().get(q).orElse(""));
    }

    /** Offstage and there is something to say or to wait for: put away until the player's own conversation is over. */
    private void defer(String node) {
        List<Frame> stack = List.copyOf(frames);
        List<String> groups = new ArrayList<>();
        for (int i = stack.size() - 2; i >= 0; i--) groups.add(stack.get(i).returnNode());
        ParkedSessionsData.get(player().server).push(player().getUUID(), new ParkedSessionsData.Parked(graphId, Optional.ofNullable(npcUuid),
                defaultStyle, groups, Optional.empty(), Optional.of(node), -1, List.of(), anchorPos, anchorDim, false, parkedErrand(), true, Optional.empty()));
        close();
    }

    // ---------------------------------------------------------------- graph walking

    /**
     * Follow every entry wire, forking through condition / gate nodes; among the nodes reached on a passing branch
     * the dialog with the highest priority wins (non-dialog nodes count as 0; ties keep wire order).
     */
    private Optional<String> pickStart(DialogGraph graph) {
        return pickFrom(graph, graph.entries().stream().map(EntryEdge::target).toList());
    }

    /** Same forking pick, seeded from arbitrary node ids (entry targets, or an input pin's wires). */
    private Optional<String> pickFrom(DialogGraph graph, List<String> seeds) {
        List<GraphNode> candidates = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String s : seeds) collectStart(graph, s, true, seen, candidates);
        GraphNode best = null;
        for (GraphNode n : candidates) {
            int p = n instanceof DialogNode d ? d.priority() : 0;
            int bp = best instanceof DialogNode bd ? bd.priority() : 0;
            if (best == null || p > bp) best = n;
        }
        return Optional.ofNullable(best).map(GraphNode::id);
    }

    private void collectStart(DialogGraph graph, @Nullable String nodeId, boolean pass, Set<String> seen, List<GraphNode> out) {
        GraphNode n = nodeId == null ? null : graph.node(nodeId);
        if (n == null || !seen.add(n.id())) return;
        switch (n) {
            case ConditionNode c -> {
                boolean v = evalBool(c, 0);
                for (Edge e : graph.outgoing(c.id(), v ? PortDef.TRUE : PortDef.FALSE)) collectStart(graph, e.toNode(), pass, seen, out);
            }
            case GateNode g -> {
                boolean v = evalBool(g, 0);
                for (Edge e : graph.outgoing(g.id(), v ? PortDef.TRUE : PortDef.FALSE)) collectStart(graph, e.toNode(), pass, seen, out);
            }
            default -> { if (pass) out.add(n); }
        }
    }

    /** Walk from {@code nodeId} until a dialog node is presented or the conversation ends. */
    private void run(@Nullable String nodeId) {
        runFrom(nodeId == null ? null : new Hop(nodeId, null));
    }

    /**
     * One complete walk. Only this entry point may end the conversation when the flow runs out — a Split's
     * branches go through {@link #walk} so an exhausted branch does not close a session the next one is
     * about to use.
     */
    private void runFrom(@Nullable Hop cur) {
        lineClaimed = false;
        waitClaimed = false;
        // A fresh walk supersedes any pause left from the last one. That includes a Wait armed by a Split
        // branch other than the one that showed the line: this runtime has a single cursor, so answering
        // the line is the end of that fan-out rather than the start of a second thread.
        waiting = null;
        answerKept = null;
        stepsLeft = MAX_STEPS;
        guarded(() -> {
            walk(cur);
            if (!closed && current == null && waiting == null) close(); // ran off the end (or hit the step guard)
        });
    }

    /** The file could be read only in part, and this node is not what its author wrote: a price may be missing from it, or a condition. */
    private boolean stopsAt(GraphNode node) {
        if (!node.incomplete()) return false;
        NpcsLd.LOGGER.error("Dialog {}: node '{}' could not be read completely, so the conversation with {} ends there", graphId, node.id(),
                lastPlayer.getGameProfile().getName());
        close();
        return true;
    }

    private void walk(@Nullable Hop cur) {
        while (cur != null && !closed && stepsLeft-- > 0) {
            GraphNode node = frames.peek().graph().node(cur.node());
            walkingAt = cur.node();
            if (node == null) {
                NpcsLd.LOGGER.warn("Dialog {}: unknown node '{}'", graphId, cur.node());
                cur = advance(cur.node(), PortDef.NEXT);
                continue;
            }
            if (stopsAt(node)) return;
            switch (node) {
                case ActionNode a -> {
                    // Every action in the list runs; open/close dialog apply after the whole list.
                    for (Action action : a.actions()) action.execute(ctx);
                    if (openRequested != null) {
                        ResourceLocation next = openRequested;
                        openRequested = null;
                        closeRequested = false;
                        graphId = next;
                        start();
                        return;
                    }
                    if (closeRequested) { closeRequested = false; close(); return; }
                    cur = advance(a.id(), PortDef.NEXT);
                }
                case ConditionNode c -> cur = advance(c.id(), c.condition().test(ctx) ? PortDef.TRUE : PortDef.FALSE);
                case GateNode g -> cur = advance(g.id(), evalBool(g, 0) ? PortDef.TRUE : PortDef.FALSE);
                case GroupNode grp -> {
                    // Enter through the port the wire used (each port is an input pin); entries and other
                    // port-less arrivals use the topmost flow pin. No flow pins → the group is skipped.
                    InputPinNode pin = cur.viaPort() != null && grp.graph().node(cur.viaPort()) instanceof InputPinNode p
                            && p.kind() == PortDef.Kind.FLOW ? p : grp.firstFlowInput().orElse(null);
                    if (pin == null) {
                        cur = grp.outputPins().stream().filter(p -> p.kind() == PortDef.Kind.FLOW).findFirst()
                                .map(p -> advance(grp.id(), p.id())).orElse(null);
                    } else {
                        frames.push(new Frame(grp.graph(), grp.id()));
                        cur = new Hop(pin.id(), null);
                    }
                }
                case InputPinNode p -> {
                    if (p.kind() != PortDef.Kind.FLOW) { cur = null; } // value pins never carry flow
                    else {
                        // Like the entry box: fork through condition / gate wires, highest dialog priority wins.
                        DialogGraph g = frames.peek().graph();
                        Optional<String> start = pickFrom(g, g.outgoing(p.id(), PortDef.OUT).stream().map(Edge::toNode).toList());
                        cur = start.map(s -> new Hop(s, null)).orElse(null);
                    }
                }
                case OutputPinNode p -> {
                    if (p.kind() != PortDef.Kind.FLOW || frames.size() <= 1 || frames.peek().returnNode() == null) { cur = null; }
                    else {
                        Frame frame = frames.pop();
                        cur = advance(frame.returnNode(), p.id());
                    }
                }
                case net.ledok.npcsld.dialog.node.RandomNode r -> {
                    DialogGraph g = frames.peek().graph();
                    List<String> connected = new ArrayList<>();
                    for (int pi = 0; pi <= r.weights().size(); pi++) {
                        String port = net.ledok.npcsld.dialog.node.RandomNode.portName(pi);
                        if (!g.outgoing(r.id(), port).isEmpty()) connected.add(port);
                    }
                    String picked = net.ledok.npcsld.dialog.node.RandomNode.pick(r, connected, player().getRandom());
                    cur = picked == null ? null : advance(r.id(), picked);
                }
                case net.ledok.npcsld.dialog.node.SplitNode sp -> {
                    // Every wired exit runs, in port order, on this one cursor.
                    List<Hop> branches = new ArrayList<>();
                    for (int pi = 0; pi <= sp.exits(); pi++) {
                        Hop h = advance(sp.id(), net.ledok.npcsld.dialog.node.SplitNode.portName(pi));
                        if (h != null) branches.add(h);
                    }
                    cur = null;
                    if (branches.isEmpty() || branchDepth >= MAX_BRANCH_DEPTH) break;
                    // Each branch starts from the frame stack the Split was reached in, so one that walks
                    // into a group — or back out of one — cannot leave the next branch in the wrong graph.
                    // The branch that claims the conversation is the exception: whatever stack it ended on
                    // is where the player's answer has to resolve, so that one is kept instead.
                    List<Frame> atSplit = List.copyOf(frames);
                    List<Frame> claimedAt = null;
                    int generation = graphGeneration;
                    branchDepth++;
                    try {
                        for (Hop branch : branches) {
                            boolean hadLine = lineClaimed;
                            walk(branch);
                            // A branch that opened another dialog owns the session now; its graph is not ours.
                            if (closed || graphGeneration != generation) break;
                            if (!hadLine && lineClaimed) claimedAt = List.copyOf(frames);
                            restoreFrames(atSplit);
                        }
                    } finally {
                        // An action throwing must not leave the depth counter or the frame stack skewed —
                        // the session outlives the exception and every later walk would run in the wrong graph.
                        branchDepth--;
                        if (!closed && graphGeneration == generation) {
                            restoreFrames(claimedAt != null ? claimedAt : atSplit);
                        }
                    }
                }
                case net.ledok.npcsld.dialog.node.QuestStartNode q -> {
                    var quest = net.ledok.npcsld.quest.QuestIndex.get().quest(q.quest());
                    boolean has = quest != null && net.ledok.npcsld.quest.QuestEngine.take(player(), quest, npcUuid);
                    cur = advance(q.id(), has ? PortDef.NEXT : net.ledok.npcsld.dialog.node.QuestStartNode.LOCKED);
                }
                case net.ledok.npcsld.dialog.node.QuestStepNode q -> {
                    net.ledok.npcsld.quest.QuestEngine.step(player(), q);
                    cur = advance(q.id(), PortDef.NEXT);
                }
                case net.ledok.npcsld.dialog.node.QuestEndNode q -> cur = switch (net.ledok.npcsld.quest.QuestEngine.finish(player(), q)) {
                    case DONE -> advance(q.id(), PortDef.NEXT);
                    case NOT_READY -> advance(q.id(), net.ledok.npcsld.dialog.node.QuestEndNode.NOT_READY);
                    case NOT_TAKEN -> null; // nothing to pay for: what follows are the rewards
                };
                case net.ledok.npcsld.dialog.node.QuestFailNode q -> {
                    net.ledok.npcsld.quest.QuestEngine.fail(player(), q);
                    cur = advance(q.id(), PortDef.NEXT);
                }
                case net.ledok.npcsld.dialog.node.WaitNode w when offstage -> { defer(w.id()); return; }
                case net.ledok.npcsld.dialog.node.WaitForNode w when offstage -> { defer(w.id()); return; }
                case DialogNode d when offstage -> { defer(d.id()); return; }
                case net.ledok.npcsld.dialog.node.WaitNode w -> {
                    Hop next = advance(w.id(), PortDef.NEXT);
                    if (next != null && !waitClaimed) { // an earlier Split branch may already own the pause
                        waitClaimed = true;
                        waiting = new WaitState(w.id(), next, List.of(), net.ledok.npcsld.dialog.node.WaitForNode.Mode.ALL, null,
                                player().serverLevel().getServer().getTickCount() + w.ticks(), 0, new long[0], List.copyOf(frames), null);
                    }
                    cur = null;
                }
                case net.ledok.npcsld.dialog.node.WaitForNode wf -> {
                    List<net.ledok.npcsld.dialog.condition.Condition> conds = wf.conditions();
                    boolean client = conds.stream().anyMatch(c -> c instanceof net.ledok.npcsld.dialog.condition.ClientCondition);
                    boolean counting = conds.stream().anyMatch(c -> c instanceof net.ledok.npcsld.dialog.condition.CountingCondition);
                    if (waitClaimed) {
                        cur = null; // an earlier Split branch already owns the pause
                    } else if (!conds.isEmpty() && !client && !counting && !lineClaimed && testNow(wf, conds)) {
                        // Already-satisfied state passes straight through: the player may have done the
                        // step while the line was still typing. Not when this walk already presented a
                        // line (the Split line-plus-wait pattern) — walking on would skip the next line,
                        // and the parked wait's first poll passes within a few ticks anyway. Client
                        // conditions can't be pre-tested (their watch is not even armed yet); counting
                        // ones count from the wait's start, so their lifetime test would be wrong here.
                        interactPending = false; // a passing wait spends the pending re-click
                        cur = advance(wf.id(), PortDef.SUCCESS);
                    } else {
                        waitClaimed = true;
                        // Armed even with nothing wired: an unwired outcome simply ends the conversation
                        // when it fires (the validator warns about it at authoring time). An empty
                        // condition list arms too and can only time out (also flagged by the validator).
                        long now = player().serverLevel().getServer().getTickCount();
                        long[] baselines = new long[conds.size()];
                        for (int ci = 0; ci < conds.size(); ci++) {
                            baselines[ci] = conds.get(ci) instanceof net.ledok.npcsld.dialog.condition.CountingCondition cc
                                    ? cc.count(ctx) : 0;
                        }
                        waiting = new WaitState(wf.id(), advance(wf.id(), PortDef.TIMEOUT), conds, wf.mode(),
                                advance(wf.id(), PortDef.SUCCESS),
                                wf.timeoutTicks() <= 0 ? Long.MAX_VALUE : now + wf.timeoutTicks(),
                                wf.abandonRadius(), baselines, List.copyOf(frames), wf);
                        // One watch per wait: the first client condition is the one the client reports on
                        // (the validator warns when a wait holds more than one).
                        conds.stream().filter(c -> c instanceof net.ledok.npcsld.dialog.condition.ClientCondition)
                                .findFirst().ifPresent(this::startClientWatch);
                        lastProgressSent = -1;
                        lastProgressIndex = -1;
                        sendProgress(waiting); // the bar appears the moment the wait arms, at 0 / N
                        cur = null;
                    }
                }
                case net.ledok.npcsld.dialog.node.BubbleNode b -> {
                    // An aside: it pops above the NPC's head and the conversation continues at once.
                    if (npc() instanceof net.ledok.npcsld.npc.NpcEntity n) {
                        DialogGraph g = frames.peek().graph();
                        n.broadcastBubble(g, b, b.text(), b.effectiveDuration(), b.range());
                    }
                    cur = advance(b.id(), PortDef.NEXT);
                }
                case DialogNode d -> {
                    boolean hadLine = lineClaimed;
                    present(d);
                    // A pinned line cannot be clicked, so one without an auto-continue timer (and with no
                    // option the player could pick) hands the flow straight on in the same walk: a
                    // wait_for behind it is armed the instant the line appears, and completing the step
                    // while the text is still typing counts. A pinned line WITH auto-continue keeps the
                    // paced behavior (line-after-line intros).
                    boolean pinnedFlow = !hadLine && lineClaimed && canContinue && d.autoContinue() <= 0
                            && d.presentation().filter("pinned"::equals).isPresent();
                    if (!pinnedFlow) return;
                    cur = advance(d.id(), PortDef.NEXT);
                }
                case OptionNode o -> cur = advance(o.id(), PortDef.NEXT); // options are normally reached via choose()
                default -> cur = advance(node.id(), PortDef.NEXT);
            }
        }
    }

    // ---------------------------------------------------------------- waiting (Wait / WaitFor nodes)

    /** How often (in ticks) a WaitFor condition is polled — steps like "opened a crafting table" don't need per-tick precision. */
    private static final int WAIT_FOR_POLL = 5;
    /** How often (in ticks) the abandon-radius check runs. */
    private static final int ABANDON_CHECK = 20;

    /** True when {@code wf}'s conditions, combined by its mode, pass right now (plain tests only). */
    private boolean testNow(net.ledok.npcsld.dialog.node.WaitForNode wf,
                            List<net.ledok.npcsld.dialog.condition.Condition> conds) {
        boolean[] values = new boolean[conds.size()];
        for (int ci = 0; ci < conds.size(); ci++) values[ci] = conds.get(ci).test(ctx);
        return wf.mode().combine(values);
    }

    /**
     * A parked walk. {@code next} is where a plain Wait resumes — or where a WaitFor's timeout leads;
     * {@code conditions}/{@code success} are set only for a WaitFor (a plain Wait carries an empty list).
     * {@code baselines} hold each counting condition's total when the wait armed, so "break 5 logs" means
     * five from now on, not lifetime. {@code frames} is the frame stack the pause was reached in — a
     * Split branch can arm a wait inside a group another left.
     */
    private record WaitState(String nodeId, @Nullable Hop next, List<net.ledok.npcsld.dialog.condition.Condition> conditions,
                             net.ledok.npcsld.dialog.node.WaitForNode.Mode mode,
                             @Nullable Hop success, long deadline, double abandonRadius, long[] baselines,
                             List<Frame> frames, @Nullable net.ledok.npcsld.dialog.node.WaitForNode source) {}

    private @Nullable WaitState waiting;
    /** Last progress value pushed to the client for the current wait; -1 = nothing sent yet. */
    private int lastProgressSent = -1;
    /** Which condition the last progress row was for — the row hands over as counters complete. */
    private int lastProgressIndex = -1;

    /**
     * Push the wait's live progress ("3 / 5") to the client, when the node asks for it and the condition
     * can count. Sent on arming and whenever the value changes — at most once per poll.
     */
    private void sendProgress(WaitState w) {
        if (w.source() == null || !w.source().showProgress()) return;
        // The row belongs to the first counting condition still short of its target; each one that
        // completes hands it to the next, and with all of them done the last row stays at N / N.
        int pick = -1, current = 0, target = 0;
        try {
            for (int ci = 0; ci < w.conditions().size(); ci++) {
                if (!(w.conditions().get(ci) instanceof net.ledok.npcsld.dialog.condition.CountingCondition cc)) continue;
                target = cc.amount();
                current = (int) Math.max(0, Math.min(target, cc.count(ctx) - w.baselines()[ci]));
                pick = ci;
                if (current < target) break;
            }
        } catch (RuntimeException e) {
            return; // the poll's own try/catch owns error handling; a progress read must never close a session
        }
        if (pick < 0) return; // no counting condition — nothing to draw
        if (pick == lastProgressIndex && current == lastProgressSent) return;
        lastProgressIndex = pick;
        lastProgressSent = current;
        String label = w.source().progressLabel();
        // The label goes through the placeholder pipe like any dialog text: {player}, {t:lang.key}, ...
        DialogNetwork.INSTANCE.sendToPlayer(player(), new DialogPayloads.WaitProgress(id,
                label.isBlank() ? net.minecraft.network.chat.Component.empty()
                        : net.ledok.npcsld.util.Placeholders.apply(w.source().progressLabelText(), player(), npc),
                current, target));
    }

    /** Called every server tick by {@link DialogSessions}. */
    void tickWait(long serverTick) {
        if (closed) return;
        ServerPlayer player = player();
        // What comes next may be given, and the dead lose it. Time goes on, so what ran out meanwhile comes right after the respawn.
        if (!player.isAlive()) return;
        if (answerKept != null) {
            int[] answer = answerKept;
            answerKept = null;
            choose(answer[0], answer[1]);
            return;
        }
        if (waiting == null) return;
        WaitState w = waiting;
        if (w.abandonRadius() > 0 && serverTick % ABANDON_CHECK == 0) {
            boolean outside = player.level().dimension() != anchorDim
                    || player.position().distanceToSqr(anchorPos) > w.abandonRadius() * w.abandonRadius();
            if (!outside) {
                respawnedAway = false; // back inside after a respawn: from here on, leaving counts again
            } else if (!respawnedAway) {
                close(); // the player walked out on a parked conversation; nothing client-side would ever report it
                return;
            }
        }
        if (!w.conditions().isEmpty() && serverTick % WAIT_FOR_POLL == 0) {
            boolean pass;
            try {
                // Counting conditions measure growth since the wait armed, not the lifetime total.
                boolean[] values = new boolean[w.conditions().size()];
                for (int ci = 0; ci < values.length; ci++) {
                    var c = w.conditions().get(ci);
                    values[ci] = c instanceof net.ledok.npcsld.dialog.condition.CountingCondition cc
                            ? cc.count(ctx) - w.baselines()[ci] >= cc.amount()
                            : c.test(ctx);
                }
                pass = w.mode().combine(values);
            } catch (RuntimeException | LinkageError e) {
                // Polled every few ticks — a throwing condition would otherwise log forever.
                NpcsLd.LOGGER.error("Dialog {}: wait_for condition failed for {}", graphId, player.getGameProfile().getName(), e);
                close();
                return;
            }
            if (pass) { interactPending = false; resume(w, w.success()); return; } // pass spends the re-click
            sendProgress(w);
        }
        if (serverTick >= w.deadline()) resume(w, w.next());
    }

    /** In a Wait For, with nothing on the screen that the player could answer: it can step aside for a moment without being missed. */
    boolean onlyWaits() {
        return waiting != null && waiting.source() != null && !canAnswer();
    }

    private boolean canAnswer() {
        if (current == null) return false;
        return !canContinue || current.autoContinue() > 0 || current.presentation().filter("pinned"::equals).isEmpty();
    }

    /** Leave the parked state through {@code hop} (null ends the conversation, as ever). */
    private void resume(WaitState w, @Nullable Hop hop) {
        waiting = null;
        // Resume in the graph the wait was reached in, not wherever the last walk happened to end.
        restoreFrames(w.frames());
        runFrom(hop);
    }

    /** Put the frame stack back exactly as {@code snapshot} had it (top of stack first). */
    private void restoreFrames(List<Frame> snapshot) {
        frames.clear();
        for (int i = snapshot.size() - 1; i >= 0; i--) frames.push(snapshot.get(i));
    }

    // ---------------------------------------------------------------- parking (relogs, restarts, /dialog pause)

    /**
     * The record {@link ParkedSessionsData} stores so this conversation can be picked back up later,
     * or null when there is nothing to come back to (no wait armed and no line on screen). Counting
     * conditions store their completed amount rather than the raw baseline: the tallies behind some of
     * them live in memory and start at zero after a restart, and "3 of 5 done" survives that.
     */
    @Nullable ParkedSessionsData.Parked snapshotParked() {
        WaitState w = waiting;
        List<Frame> stack = w != null ? w.frames() : List.copyOf(frames);
        if (w == null && current == null) return null;
        // The frames list is top-of-stack first; the stored path reads root → innermost group.
        List<String> groups = new ArrayList<>();
        for (int i = stack.size() - 2; i >= 0; i--) groups.add(stack.get(i).returnNode());
        long remaining = -1;
        List<Long> progress = List.of();
        if (w != null) {
            long now = player().serverLevel().getServer().getTickCount();
            if (w.deadline() != Long.MAX_VALUE) remaining = Math.max(0, w.deadline() - now);
            Long[] done = new Long[w.conditions().size()];
            for (int ci = 0; ci < done.length; ci++) {
                long d = 0;
                if (w.conditions().get(ci) instanceof net.ledok.npcsld.dialog.condition.CountingCondition cc) {
                    try { d = Math.max(0, cc.count(ctx) - w.baselines()[ci]); } catch (RuntimeException ignored) {}
                }
                done[ci] = d;
            }
            progress = List.of(done);
        }
        return new ParkedSessionsData.Parked(graphId, Optional.ofNullable(npcUuid), defaultStyle, groups,
                Optional.ofNullable(w != null ? w.nodeId() : null),
                Optional.ofNullable(current != null ? current.id() : null),
                remaining, progress, anchorPos, anchorDim, respawnedAway, parkedErrand(), false, Optional.empty());
    }

    /**
     * Re-arm a parked conversation on this fresh session: rebuild the frame stack, show the line that
     * was on screen, and park in the same wait with its timeout and counted progress carried over.
     * False when the dialog moved on underneath it (graph deleted, group or wait node gone) — the
     * record is simply dropped then; loading stays permissive, resuming does not.
     */
    boolean restoreParked(ParkedSessionsData.Parked parked) {
        if (!enter(parked.groupPath())) return false;
        DialogGraph g = frames.peek().graph();
        if (parked.fresh()) { // put away before it was ever begun: from this node on nothing has happened yet
            String node = parked.lineNode().orElse("");
            if (g.node(node) == null) return false;
            if (parked.port().isPresent()) runFrom(advance(node, parked.port().get()));
            else run(node);
            return true;
        }
        GraphNode wait = parked.waitNode().map(g::node).orElse(null);
        boolean hasWait = wait instanceof net.ledok.npcsld.dialog.node.WaitNode
                || wait instanceof net.ledok.npcsld.dialog.node.WaitForNode;
        if (parked.waitNode().isPresent() && !hasWait) return false;
        // An edited-away line is not fatal while the wait still stands — it just is not shown again.
        if (parked.lineNode().isPresent() && g.node(parked.lineNode().get()) instanceof DialogNode d) {
            present(d);
        } else if (!hasWait) {
            return false; // nothing to show and nothing to wait for
        }
        long now = player().serverLevel().getServer().getTickCount();
        switch (wait) {
            case net.ledok.npcsld.dialog.node.WaitForNode wf -> {
                List<net.ledok.npcsld.dialog.condition.Condition> conds = wf.conditions();
                // A condition list edited under the record restarts its counts from zero.
                List<Long> progress = parked.progress().size() == conds.size() ? parked.progress() : List.of();
                long[] baselines = new long[conds.size()];
                for (int ci = 0; ci < conds.size(); ci++) {
                    if (!(conds.get(ci) instanceof net.ledok.npcsld.dialog.condition.CountingCondition cc)) continue;
                    long count = 0;
                    try { count = cc.count(ctx); } catch (RuntimeException ignored) {}
                    baselines[ci] = count - (progress.isEmpty() ? 0 : progress.get(ci));
                }
                waiting = new WaitState(wf.id(), advance(wf.id(), PortDef.TIMEOUT), conds, wf.mode(),
                        advance(wf.id(), PortDef.SUCCESS),
                        parked.remainingTicks() < 0 ? Long.MAX_VALUE : now + Math.max(1, parked.remainingTicks()),
                        wf.abandonRadius(), baselines, List.copyOf(frames), wf);
                conds.stream().filter(c -> c instanceof net.ledok.npcsld.dialog.condition.ClientCondition)
                        .findFirst().ifPresent(this::startClientWatch);
                lastProgressSent = -1;
                lastProgressIndex = -1;
                sendProgress(waiting);
            }
            case net.ledok.npcsld.dialog.node.WaitNode w -> waiting = new WaitState(w.id(),
                    advance(w.id(), PortDef.NEXT), List.of(), net.ledok.npcsld.dialog.node.WaitForNode.Mode.ALL, null,
                    now + Math.max(1, parked.remainingTicks() < 0 ? w.ticks() : parked.remainingTicks()),
                    0, new long[0], List.copyOf(frames), null);
            case null, default -> {} // line-only pause: the shown line's options/continue drive on from here
        }
        return true;
    }

    /**
     * The next position after leaving {@code (nodeId, port)} in the current frame, or null when nothing is
     * wired there (the conversation ends; groups exit only through their output pins).
     */
    private @Nullable Hop advance(String nodeId, String port) {
        return frames.peek().graph().outgoing(nodeId, port).stream().findFirst()
                .map(e -> new Hop(e.toNode(), e.toPort())).orElse(null);
    }

    /** What {@code dialog} offers this moment: edges out of its 'options' port, walked through condition / gate nodes, top to bottom. */
    private List<Offered> optionsNow(DialogNode dialog) {
        java.util.Map<String, Offered> found = new java.util.LinkedHashMap<>();
        collectOptions(frames.peek().graph(), dialog.id(), PortDef.OPTIONS, true, new HashSet<>(), new java.util.HashMap<>(), found);
        List<Offered> list = new ArrayList<>(found.values());
        list.sort(Comparator.<Offered>comparingDouble(o -> o.node().pos().y()).thenComparingDouble(o -> o.node().pos().x()));
        return List.copyOf(list);
    }

    /**
     * Follow {@code port} out of {@code nodeId}: option nodes are collected ({@code pass} = the branch leading here
     * held); condition and gate nodes fork into their true / false ports. Options on a failed branch are dropped
     * unless their lock mode says to show them disabled; one way that holds is enough, whatever the others say.
     */
    private void collectOptions(DialogGraph graph, String nodeId, String port, boolean pass, Set<String> seen,
                                java.util.Map<String, Boolean> values, java.util.Map<String, Offered> out) {
        for (Edge e : graph.outgoing(nodeId, port)) {
            GraphNode t = graph.node(e.toNode());
            switch (t) {
                case OptionNode o -> {
                    if (pass) out.put(o.id(), new Offered(o, true));
                    else if (o.lockMode() == OptionNode.LockMode.DISABLE) out.putIfAbsent(o.id(), new Offered(o, false));
                }
                case ConditionNode c -> {
                    if (!seen.add(pass + c.id())) continue;
                    boolean v = values.computeIfAbsent(c.id(), k -> evalBool(c, 0));
                    collectOptions(graph, c.id(), PortDef.TRUE, pass && v, seen, values, out);
                    collectOptions(graph, c.id(), PortDef.FALSE, pass && !v, seen, values, out);
                }
                case GateNode g -> {
                    if (!seen.add(pass + g.id())) continue;
                    boolean v = values.computeIfAbsent(g.id(), k -> evalBool(g, 0));
                    collectOptions(graph, g.id(), PortDef.TRUE, pass && v, seen, values, out);
                    collectOptions(graph, g.id(), PortDef.FALSE, pass && !v, seen, values, out);
                }
                case null, default -> {}
            }
        }
    }

    /**
     * A graph while evaluating boolean values: {@code parent} is the enclosing level and {@code groupId} the
     * group node there whose sub-graph this is (both null at the root). Lets values cross group boundaries.
     */
    private record EvalCtx(DialogGraph graph, @Nullable EvalCtx parent, @Nullable String groupId) {}

    /** The context of the frame currently being walked. */
    private EvalCtx evalCtx() {
        EvalCtx ec = null;
        var it = frames.descendingIterator(); // bottom (root) → top (current)
        while (it.hasNext()) {
            Frame f = it.next();
            ec = new EvalCtx(f.graph(), ec, f.returnNode());
        }
        return ec;
    }

    private boolean evalBool(GraphNode node, int depth) {
        boolStepsLeft = BoolEval.MAX_STEPS;
        return evalBool(evalCtx(), node, null, depth);
    }

    /** What one value may cost: gates wired in a circle double the work with every round, long before the depth ends it. */
    private int boolStepsLeft;

    /**
     * Boolean value read from {@code node} (via output {@code port} where it matters). Conditions and gates
     * evaluate directly; a group's boolean output port reads the value wired into that pin inside; a boolean
     * input pin reads the value wired into the group's port one level up.
     */
    private boolean evalBool(EvalCtx ec, @Nullable GraphNode node, @Nullable String port, int depth) {
        if (depth > MAX_BOOL_DEPTH || boolStepsLeft-- <= 0 || node == null) return false;
        return switch (node) {
            case ConditionNode c -> c.condition().test(ctx);
            case GateNode g -> {
                List<Edge> inputs = ec.graph().incoming(g.id(), PortDef.INPUTS);
                boolean[] values = new boolean[inputs.size()];
                for (int i = 0; i < values.length; i++) {
                    Edge e = inputs.get(i);
                    values[i] = evalBool(ec, ec.graph().node(e.fromNode()), e.fromPort(), depth + 1);
                }
                yield values.length > 0 && g.mode().combine(values);
            }
            case GroupNode grp -> {
                if (port == null || !(grp.graph().node(port) instanceof OutputPinNode pin) || pin.kind() != PortDef.Kind.BOOL) yield false;
                List<Edge> in = grp.graph().incoming(pin.id(), PortDef.IN);
                if (in.isEmpty()) yield false;
                EvalCtx child = new EvalCtx(grp.graph(), ec, grp.id());
                yield evalBool(child, grp.graph().node(in.get(0).fromNode()), in.get(0).fromPort(), depth + 1);
            }
            case InputPinNode pin -> {
                if (pin.kind() != PortDef.Kind.BOOL || ec.parent() == null || ec.groupId() == null) yield false;
                List<Edge> in = ec.parent().graph().incoming(ec.groupId(), pin.id());
                if (in.isEmpty()) yield false;
                yield evalBool(ec.parent(), ec.parent().graph().node(in.get(0).fromNode()), in.get(0).fromPort(), depth + 1);
            }
            default -> false;
        };
    }

    /** How long a quest's own line stays once it is typed, when its maker set no time. */
    private static final int ASIDE_TICKS = 80;

    /** The NPC's name while its chunk is not loaded: a quest may speak up anywhere. */
    private Component absentName(ServerPlayer player) {
        var home = npcUuid == null ? null : net.ledok.npcsld.quest.Placements.get(player.server).of(npcUuid);
        return home == null ? Component.empty() : home.name();
    }

    /** What an answer that leads straight to a quest's ending, or into a quest, costs: who will be glad and who won't, and which quests it fails. */
    private static Component consequences(DialogGraph graph, OptionNode option, ServerPlayer player) {
        String at = graph.next(option.id(), PortDef.NEXT).orElse(null);
        net.minecraft.network.chat.MutableComponent out = Component.empty();
        for (int i = 0; i < 8 && at != null; i++) {
            GraphNode n = graph.node(at);
            if (n instanceof net.ledok.npcsld.dialog.node.QuestEndNode end) out.append(net.ledok.npcsld.quest.QuestFeed.optionHint(player, end));
            else if (n instanceof net.ledok.npcsld.dialog.node.QuestStartNode start) out.append(net.ledok.npcsld.quest.QuestFeed.optionHint(player, start));
            else if (!(n instanceof ActionNode)) break;
            at = graph.next(at, PortDef.NEXT).orElse(null);
        }
        return out;
    }

    private void present(DialogNode dialog) {
        if (lineClaimed) return; // an earlier Split branch already owns what the player sees
        lineClaimed = true;
        // A fresh line spends any pending re-click: it was aimed at the step before this line, and
        // letting it live on would insta-pass whichever talked_again wait comes later.
        interactPending = false;
        DialogGraph graph = frames.peek().graph();
        current = dialog;

        offered = optionsNow(dialog);
        canContinue = offered.stream().noneMatch(Offered::enabled);

        Entity npc = npc(); // re-resolved: a restored or long-parked conversation may hold a stale instance
        ServerPlayer player = player();
        List<DialogPayloads.OptionView> views = new ArrayList<>();
        for (int i = 0; i < offered.size(); i++) {
            Component text = Placeholders.apply(offered.get(i).node().text(), player, npc);
            Component hint = consequences(graph, offered.get(i).node(), player);
            if (!hint.getString().isEmpty()) text = Component.empty().append(text).append(hint);
            views.add(new DialogPayloads.OptionView(i, text, offered.get(i).enabled()));
        }
        Component speaker = Placeholders.apply(dialog.speaker().orElseGet(() -> npc != null ? npc.getDisplayName() : absentName(player)), player, npc);
        // A line nobody asked for must not take the controls away in the middle of a fight, unless its maker says so or it
        // needs an answer: it shows at the side and goes by itself.
        boolean aside = errand != null && canContinue && dialog.presentation().isEmpty();
        DialogPayloads.DialogView view = new DialogPayloads.DialogView(
                speaker, Placeholders.apply(dialog.text(), player, npc), views, canContinue,
                dialog.style().or(() -> defaultStyle), aside ? Optional.of("pinned") : dialog.presentation(),
                aside && dialog.autoContinue() <= 0 ? ASIDE_TICKS : dialog.autoContinue(), dialog.highlight());
        viewId++;
        DialogNetwork.INSTANCE.sendToPlayer(player, new DialogPayloads.Update(id, npc != null ? npc.getId() : -1, viewId, view));
    }
}
