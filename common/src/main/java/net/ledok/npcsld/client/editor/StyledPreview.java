package net.ledok.npcsld.client.editor;

import com.mojang.blaze3d.vertex.PoseStack;
import net.ledok.npcsld.client.dialog.DialogPresentation;
import net.ledok.npcsld.client.dialog.DialogStyle;
import net.ledok.npcsld.client.dialog.DialogStyles;
import net.ledok.npcsld.client.dialog.InlineIcons;
import net.ledok.npcsld.client.npc.NpcBubbles;
import net.ledok.npcsld.client.watch.ClientKeyText;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.Edge;
import net.ledok.npcsld.dialog.PortDef;
import net.ledok.npcsld.dialog.node.BubbleNode;
import net.ledok.npcsld.dialog.node.ConditionNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GateNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.npcsld.util.Placeholders;
import net.ledok.vectorlib.client.canvas.CanvasNode;
import net.ledok.vectorlib.client.canvas.CanvasRenderContext;
import net.ledok.vectorlib.client.canvas.Interactive;
import net.ledok.vectorlib.client.canvas.Rect;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The real styled panel an edited text is shown in, built from the editor's graph the way the runtime builds it:
 * a line with its speaker and options, an option inside the line that offers it, or a speech bubble. Used by the
 * text editor's preview pane and by {@link DialogPreviewScreen}.
 */
final class StyledPreview {
    private StyledPreview() {}

    /** What kind of styled text is edited. */
    enum Kind { DIALOG, OPTION, BUBBLE }

    /**
     * Where an edited text lives: a node of the graph being edited. The graph is read on every rebuild — it can
     * change under an open popup (other edits, undo) — and a node that is gone previews as the text alone.
     */
    record Home(Kind kind, String nodeId, Supplier<DialogGraph> graph) {}

    /**
     * A built preview. {@code dialog} is the presentation of a line (null for a bubble); {@code style} is the
     * resolved style with the node's presentation override applied; {@code seeThrough} is the bubble node's flag.
     */
    record Built(VectorCanvas canvas, @Nullable DialogPresentation dialog, DialogStyle style, boolean seeThrough) {}

    /** Every style, sorted by id, for the preview's style dropdown. */
    static List<ResourceLocation> styleIds() {
        List<ResourceLocation> ids = new ArrayList<>(DialogStyles.get().all().keySet());
        ids.sort(Comparator.comparing(ResourceLocation::toString));
        return ids;
    }

    /** The style the text gets in play: the node's override (an option: its line's), else the NPC's, else the default. */
    static ResourceLocation defaultStyle(Home home, @Nullable NpcEntity npc) {
        DialogGraph graph = home.graph().get();
        GraphNode node = graph != null ? graph.node(home.nodeId()) : null;
        Optional<ResourceLocation> own = switch (node) {
            case DialogNode d -> d.style();
            case BubbleNode b -> b.style();
            case OptionNode o -> Optional.ofNullable(offeringDialog(graph, o.id())).flatMap(DialogNode::style);
            case null, default -> Optional.empty();
        };
        return known(own.or(() -> npc != null ? npc.data().style() : Optional.empty()).orElse(DialogStyle.DEFAULT_ID));
    }

    /** An id the style list has; an unknown one falls to the default, as the runtime resolves it (without its log line per key). */
    private static ResourceLocation known(ResourceLocation id) {
        return DialogStyles.get().all().containsKey(id) ? id : DialogStyle.DEFAULT_ID;
    }

    /** Build the preview of {@code edited} (the editor's current text, unresolved) in the style {@code styleId}. */
    static Built build(Home home, Component edited, ResourceLocation styleId, @Nullable NpcEntity npc) {
        DialogGraph graph = home.graph().get();
        GraphNode node = graph != null ? graph.node(home.nodeId()) : null;
        DialogStyle style = DialogStyles.get().resolve(known(styleId));
        if (home.kind() == Kind.BUBBLE) {
            DialogStyle.Bubble b = style.bubble();
            Component shown = ClientKeyText.apply(resolve(edited, npc), true, b.itemLight(), InlineIcons.NpcFace.of(npc));
            return new Built(NpcBubbles.canvas(b, shown), null, style, node instanceof BubbleNode bn && bn.seeThrough());
        }

        DialogNode dialog = switch (node) {
            case DialogNode d -> d;
            case OptionNode o -> offeringDialog(graph, o.id());
            case null, default -> null;
        };
        Component body = home.kind() == Kind.DIALOG ? edited : dialog != null ? dialog.text() : Component.empty();
        List<DialogPayloads.OptionView> views = new ArrayList<>();
        boolean editedShown = false;
        for (OptionNode o : dialog != null ? options(graph, dialog.id()) : List.<OptionNode>of()) {
            boolean mine = home.kind() == Kind.OPTION && o.id().equals(home.nodeId());
            editedShown |= mine;
            // All enabled: which conditions pass depends on a player's state the editor does not have.
            views.add(new DialogPayloads.OptionView(views.size(), resolve(mine ? edited : o.text(), npc), true));
        }
        // An option no line offers yet shows alone, under an empty body.
        if (home.kind() == Kind.OPTION && !editedShown) {
            views.add(new DialogPayloads.OptionView(views.size(), resolve(edited, npc), true));
        }
        Component speaker = dialog != null && dialog.speaker().isPresent() ? dialog.speaker().get()
                : npc != null ? npc.getDisplayName() : Component.empty();
        Optional<String> presentation = dialog != null ? dialog.presentation() : Optional.empty();

        // As ClientDialogState.handleUpdate: the node's presentation override, then the client passes at the style's item light.
        DialogStyle finalStyle = presentation.flatMap(DialogStyle.PlacementMode::parse)
                .map(m -> style.withPlacement(style.placement().withMode(m))).orElse(style);
        DialogPayloads.DialogView view = new DialogPayloads.DialogView(resolve(speaker, npc), resolve(body, npc), views,
                views.isEmpty(), Optional.of(styleId), presentation, 0);
        view = ClientKeyText.apply(view, finalStyle.placement().itemLight(), InlineIcons.NpcFace.of(npc));
        DialogPresentation p = new DialogPresentation(finalStyle, view);
        return new Built(p.canvas(), p, finalStyle, false);
    }

    /** Server-side placeholders resolved for this client's player, as the text editor's plain preview does. */
    private static Component resolve(Component text, @Nullable NpcEntity npc) {
        var player = Minecraft.getInstance().player;
        return player != null ? Placeholders.preview(text, player, npc, LangKeys::serverText) : text;
    }

    /**
     * The options a line offers, as {@code DialogSession.collectOptions} walks them — through condition and gate
     * nodes on both branches, since the editor cannot tell which pass — sorted by canvas position like the runtime.
     */
    private static List<OptionNode> options(DialogGraph graph, String dialogId) {
        List<OptionNode> out = new ArrayList<>();
        collectOptions(graph, dialogId, PortDef.OPTIONS, new HashSet<>(), out);
        out.sort(Comparator.<OptionNode>comparingDouble(o -> o.pos().y()).thenComparingDouble(o -> o.pos().x()));
        return out;
    }

    private static void collectOptions(DialogGraph graph, String nodeId, String port, Set<String> seen, List<OptionNode> out) {
        for (Edge e : graph.outgoing(nodeId, port)) {
            switch (graph.node(e.toNode())) {
                case OptionNode o -> { if (seen.add(o.id())) out.add(o); }
                case ConditionNode c -> {
                    if (!seen.add(c.id())) continue;
                    collectOptions(graph, c.id(), PortDef.TRUE, seen, out);
                    collectOptions(graph, c.id(), PortDef.FALSE, seen, out);
                }
                case GateNode g -> {
                    if (!seen.add(g.id())) continue;
                    collectOptions(graph, g.id(), PortDef.TRUE, seen, out);
                    collectOptions(graph, g.id(), PortDef.FALSE, seen, out);
                }
                case null, default -> {}
            }
        }
    }

    /**
     * The line that offers an option — wired from its options port, directly or through condition and gate nodes —
     * or null. Several lines can offer one option; the topmost (then leftmost) on the canvas is shown.
     */
    private static @Nullable DialogNode offeringDialog(DialogGraph graph, String optionId) {
        List<DialogNode> found = new ArrayList<>();
        offering(graph, optionId, new HashSet<>(), found);
        return found.stream().min(Comparator.<DialogNode>comparingDouble(d -> d.pos().y())
                .thenComparingDouble(d -> d.pos().x())).orElse(null);
    }

    private static void offering(DialogGraph graph, String nodeId, Set<String> seen, List<DialogNode> out) {
        for (Edge e : graph.incoming(nodeId, PortDef.IN)) {
            GraphNode from = graph.node(e.fromNode());
            if (from instanceof DialogNode d && e.fromPort().equals(PortDef.OPTIONS)) {
                if (!out.contains(d)) out.add(d);
            } else if ((from instanceof ConditionNode || from instanceof GateNode)
                    && (e.fromPort().equals(PortDef.TRUE) || e.fromPort().equals(PortDef.FALSE)) && seen.add(from.id())) {
                offering(graph, from.id(), seen, out);
            }
        }
    }

    /**
     * Draws a preview's canvas inside another canvas (the text editor popup), scaled as a whole. The hosted canvas is
     * rendered, never adopted: it keeps no parent, so its own root and canvas lookups stay its own. It draws in the
     * host's context, so a scroll panel around the host clips it. Rows light up under the pointer.
     */
    static final class Host extends CanvasNode implements Interactive {
        /** Space around the panel inside the host, in host units. */
        static final float MARGIN = 4;

        private @Nullable Built built;
        private float scale = 1;

        void show(Built built, float scale) {
            this.built = built;
            this.scale = scale;
            markNeedsLayout();
        }

        float width() { return built == null ? 0 : built.canvas().width() * scale + 2 * MARGIN; }
        float height() { return built == null ? 0 : built.canvas().height() * scale + 2 * MARGIN; }

        /** Whether {@code node} belongs to the hosted canvas (for item tooltips: the editor's pick ends at the host). */
        boolean hosts(CanvasNode node) { return built != null && node.root() == built.canvas(); }

        @Override
        public Rect bounds() { return new Rect(0, 0, width(), height()); }

        @Override
        protected void draw(CanvasRenderContext ctx) {
            if (built == null) return;
            PoseStack pose = ctx.pose();
            pose.pushPose();
            pose.translate(MARGIN, MARGIN, 0);
            pose.scale(scale, scale, 1);
            built.canvas().render(ctx);
            pose.popPose();
        }

        @Override
        public boolean onMouseMove(float x, float y) {
            DialogPresentation p = built != null ? built.dialog() : null;
            if (p != null) {
                float[] l = p.canvas().transform.toLocal((x - MARGIN) / scale, (y - MARGIN) / scale);
                p.hover(p.rowAt(l[0], l[1]));
            }
            return false;
        }

        @Override
        public void onHoverChanged(boolean hovered) {
            if (!hovered && built != null && built.dialog() != null) built.dialog().hover(-1);
        }
    }
}
