package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.util.Codecs;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Optional;

/**
 * A line the NPC says. Options attach to the {@code options} port; if none are visible, flow continues via
 * {@code next} (auto-advance) or the dialog ends.
 * <p>
 * There is one canonical constructor on purpose: every field is carried through {@code withX} methods, so
 * adding another one breaks call sites loudly instead of silently resetting it.
 *
 * @param speaker      overrides the NPC's display name for this line.
 * @param style        style id override (resource-pack JSON, M2.4).
 * @param presentation presentation override: one of {@link #PRESENTATIONS} (M2.4).
 * @param priority     when several entry candidates pass, the highest priority starts the conversation.
 * @param autoContinue ticks to wait after the text finishes before continuing on its own; 0 never does.
 * @param highlight    a named part of the open VectorLib screen to spotlight while this line shows (a mod's node id,
 *                     e.g. {@code eden_ld:hub/tab/mail}); for pinned lines, which leave screens visible.
 */
public final class DialogNode extends GraphNode {
    /** Cap on {@link #autoContinue}: an hour, matching {@code PassiveEntryNode}'s restart delay. */
    public static final int MAX_AUTO_CONTINUE = 20 * 60 * 60;

    /**
     * Accepted {@code presentation} values — the lowercase names of the client's {@code PlacementMode}.
     * Kept as strings here because the enum lives in client-only code; the codec rejects anything else.
     */
    public static final List<String> PRESENTATIONS = List.of("screen", "world_anchored", "in_world", "pinned");
    private static final Codec<String> PRESENTATION_CODEC = Codec.STRING.validate(s -> PRESENTATIONS.contains(s)
            ? com.mojang.serialization.DataResult.success(s)
            : com.mojang.serialization.DataResult.error(() -> "Unknown presentation '" + s + "' (expected one of " + PRESENTATIONS + ")"));

    public static final MapCodec<DialogNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            Codecs.TEXT.fieldOf("text").forGetter(n -> n.text),
            Codecs.TEXT.optionalFieldOf("speaker").forGetter(n -> n.speaker),
            ResourceLocation.CODEC.optionalFieldOf("style").forGetter(n -> n.style),
            PRESENTATION_CODEC.optionalFieldOf("presentation").forGetter(n -> n.presentation),
            Codec.INT.optionalFieldOf("priority", 0).forGetter(n -> n.priority),
            Codec.intRange(0, MAX_AUTO_CONTINUE).optionalFieldOf("auto_continue", 0).forGetter(n -> n.autoContinue),
            Codec.STRING.optionalFieldOf("highlight").forGetter(n -> n.highlight)
    ).apply(i, DialogNode::new));

    private final Component text;
    private final Optional<Component> speaker;
    private final Optional<ResourceLocation> style;
    private final Optional<String> presentation;
    private final int priority;
    private final int autoContinue;
    private final Optional<String> highlight;

    public DialogNode(Common common, Component text, Optional<Component> speaker,
                      Optional<ResourceLocation> style, Optional<String> presentation, int priority,
                      int autoContinue, Optional<String> highlight) {
        super(common);
        this.text = text;
        this.speaker = speaker;
        this.style = style;
        this.presentation = presentation;
        this.priority = priority;
        this.autoContinue = autoContinue;
        this.highlight = highlight.filter(s -> !s.isBlank());
    }

    public static DialogNode of(String id, Component text) {
        return new DialogNode(Common.of(id), text, Optional.empty(), Optional.empty(), Optional.empty(), 0, 0, Optional.empty());
    }

    public Component text() { return text; }
    public Optional<Component> speaker() { return speaker; }
    public Optional<ResourceLocation> style() { return style; }
    public Optional<String> presentation() { return presentation; }
    public int priority() { return priority; }
    /** Ticks after the text is fully shown before the line continues by itself; 0 = never. */
    public int autoContinue() { return autoContinue; }
    /** The screen part spotlighted while this line shows (see the class docs); empty = none. */
    public Optional<String> highlight() { return highlight; }

    private DialogNode copy(Common c, Component txt, Optional<Component> spk, Optional<ResourceLocation> st,
                            Optional<String> pres, int prio, int auto) {
        return new DialogNode(c, txt, spk, st, pres, prio, auto, highlight);
    }

    public DialogNode withText(Component t) { return copy(common, t, speaker, style, presentation, priority, autoContinue); }
    public DialogNode withSpeaker(Optional<Component> s) { return copy(common, text, s, style, presentation, priority, autoContinue); }
    public DialogNode withStyle(Optional<ResourceLocation> s) { return copy(common, text, speaker, s, presentation, priority, autoContinue); }
    public DialogNode withPresentation(Optional<String> p) { return copy(common, text, speaker, style, p, priority, autoContinue); }
    public DialogNode withPriority(int p) { return copy(common, text, speaker, style, presentation, p, autoContinue); }
    public DialogNode withHighlight(Optional<String> h) {
        return new DialogNode(common, text, speaker, style, presentation, priority, autoContinue, h);
    }
    public DialogNode withAutoContinue(int ticks) {
        return copy(common, text, speaker, style, presentation, priority, Math.max(0, Math.min(MAX_AUTO_CONTINUE, ticks)));
    }

    @Override
    public NodeType<?> type() { return NodeTypes.DIALOG; }

    @Override
    public DialogNode withPos(NodePos pos) {
        return copy(common.withPos(pos), text, speaker, style, presentation, priority, autoContinue);
    }

    @Override
    public DialogNode withId(String id) {
        return copy(common.withId(id), text, speaker, style, presentation, priority, autoContinue);
    }
}
