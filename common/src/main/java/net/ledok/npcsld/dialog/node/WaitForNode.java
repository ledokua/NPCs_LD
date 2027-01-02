package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.util.Codecs;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Parks the conversation until its conditions pass ({@code success}) or {@code timeoutTicks} run out
 * ({@code timeout}). The conditions are polled server-side every few ticks, so any condition type works —
 * "craft a pickaxe" is just an item condition behind this node. With several conditions, {@code mode}
 * decides whether ALL of them have to hold at once or ANY one is enough ("deal damage AND cast a spell").
 * <p>
 * {@code timeoutTicks} of 0 (the default) waits forever. While parked, {@code abandonRadius} (blocks from
 * where the conversation started, 0 = off, the default) quietly closes the session of a player who
 * wandered off — an opt-in safety net for pinned free-walk dialogs, whose overlay has no close button.
 * Both default off: a quest step must survive however long the player takes and however far the errand
 * leads, and a session silently closing mid-quest reads as "my progress randomly reset".
 * <p>
 * {@code showProgress} renders a live progress row on the player's dialog while the wait is parked on a
 * counting condition ("Zombies slain — 3 / 5"), labelled {@code progressLabel} (blank = just the numbers), a
 * Markdown string ({@link net.ledok.vectorlib.text.MarkdownText}) parsed once into {@link #progressLabelText()}.
 * With several counting conditions it shows the first one not yet complete, moving on as each finishes.
 */
public final class WaitForNode extends GraphNode {
    /** Same one-hour cap as {@link WaitNode}. */
    public static final int MAX_TIMEOUT = 20 * 60 * 60;

    /** How several conditions combine: every one must hold at the same poll, or any single one. */
    public enum Mode {
        ALL, ANY;

        public static final Codec<Mode> CODEC = Codecs.lowercaseEnum(Mode.class);

        public boolean combine(boolean[] values) {
            if (values.length == 0) return false;
            if (this == ALL) { for (boolean v : values) if (!v) return false; return true; }
            for (boolean v : values) if (v) return true;
            return false;
        }
    }

    public static final MapCodec<WaitForNode> CODEC = noticingGaps(RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            Condition.CODEC.listOf().optionalFieldOf("conditions", List.of()).forGetter(WaitForNode::conditions),
            // Pre-multi-condition graphs stored one condition under this key; always written as "conditions" now.
            Condition.CODEC.optionalFieldOf("condition").forGetter(n -> Optional.<Condition>empty()),
            Mode.CODEC.optionalFieldOf("mode", Mode.ALL).forGetter(WaitForNode::mode),
            // Both default OFF: a quest step must survive however long the player takes and however far
            // the errand leads. A wait that can silently close mid-quest is opt-in, never a default.
            Codec.intRange(0, MAX_TIMEOUT).optionalFieldOf("timeout_ticks", 0).forGetter(WaitForNode::timeoutTicks),
            Codec.doubleRange(0, 1024).optionalFieldOf("abandon_radius", 0.0).forGetter(WaitForNode::abandonRadius),
            Codec.BOOL.optionalFieldOf("show_progress", false).forGetter(WaitForNode::showProgress),
            Codec.STRING.optionalFieldOf("progress_label", "").forGetter(WaitForNode::progressLabel)
    ).apply(i, (common, conditions, legacy, mode, timeout, abandon, show, label) -> new WaitForNode(
            common, conditions.isEmpty() ? legacy.map(List::of).orElse(List.of()) : conditions,
            mode, timeout, abandon, show, label))));

    private final List<Condition> conditions;
    private final Mode mode;
    private final int timeoutTicks;
    private final double abandonRadius;
    private final boolean showProgress;
    private final String progressLabel;
    private volatile net.minecraft.network.chat.@org.jetbrains.annotations.Nullable Component progressLabelText;

    public WaitForNode(Common common, List<Condition> conditions, Mode mode, int timeoutTicks,
                       double abandonRadius, boolean showProgress, String progressLabel) {
        super(common);
        this.conditions = List.copyOf(conditions);
        this.mode = mode;
        this.timeoutTicks = timeoutTicks;
        this.abandonRadius = abandonRadius;
        this.showProgress = showProgress;
        this.progressLabel = progressLabel;
    }

    public WaitForNode(Common common, Condition condition, int timeoutTicks, double abandonRadius) {
        this(common, List.of(condition), Mode.ALL, timeoutTicks, abandonRadius, false, "");
    }

    public static WaitForNode of(String id, Condition condition, int timeoutTicks) {
        return new WaitForNode(Common.of(id), condition, timeoutTicks, 0.0);
    }

    /** Never null, possibly empty (the validator warns; such a wait can only time out). */
    public List<Condition> conditions() { return conditions; }
    public Mode mode() { return mode; }
    /** Ticks before flow leaves through {@code timeout}; 0 = wait forever. */
    public int timeoutTicks() { return timeoutTicks; }
    /** Blocks from the conversation's start position before a parked session closes itself; 0 = never. */
    public double abandonRadius() { return abandonRadius; }
    /** Show a live progress row on the dialog while parked (counting conditions only). */
    public boolean showProgress() { return showProgress; }
    /** Label above the progress numbers, as Markdown; blank shows just "current / target". */
    public String progressLabel() { return progressLabel; }

    /** {@link #progressLabel()} parsed as Markdown, once per node. */
    public net.minecraft.network.chat.Component progressLabelText() {
        net.minecraft.network.chat.Component text = progressLabelText;
        if (text == null) progressLabelText = text = net.ledok.vectorlib.text.MarkdownText.parse(progressLabel);
        return text;
    }

    public WaitForNode withConditions(List<Condition> c) { return new WaitForNode(common, c, mode, timeoutTicks, abandonRadius, showProgress, progressLabel); }
    public WaitForNode withAddedCondition(Condition c) {
        List<Condition> next = new ArrayList<>(conditions);
        next.add(c);
        return withConditions(next);
    }
    public WaitForNode withMode(Mode m) { return new WaitForNode(common, conditions, m, timeoutTicks, abandonRadius, showProgress, progressLabel); }
    public WaitForNode withTimeoutTicks(int t) { return new WaitForNode(common, conditions, mode, t, abandonRadius, showProgress, progressLabel); }
    public WaitForNode withAbandonRadius(double r) { return new WaitForNode(common, conditions, mode, timeoutTicks, r, showProgress, progressLabel); }
    public WaitForNode withShowProgress(boolean s) { return new WaitForNode(common, conditions, mode, timeoutTicks, abandonRadius, s, progressLabel); }
    public WaitForNode withProgressLabel(String l) { return new WaitForNode(common, conditions, mode, timeoutTicks, abandonRadius, showProgress, l); }

    @Override
    public NodeType<?> type() { return NodeTypes.WAIT_FOR; }

    @Override
    public WaitForNode withPos(NodePos pos) { return new WaitForNode(common.withPos(pos), conditions, mode, timeoutTicks, abandonRadius, showProgress, progressLabel); }

    @Override
    public WaitForNode withId(String id) { return new WaitForNode(common.withId(id), conditions, mode, timeoutTicks, abandonRadius, showProgress, progressLabel); }
}
