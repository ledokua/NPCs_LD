package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.List;
import java.util.Optional;

/**
 * A line spoken above the NPC's head as a speech bubble — no dialog screen, no options, nobody has to be
 * talking to it. The building block of ambient loops (start them at a {@link PassiveEntryNode}); it also
 * works inside a conversation as an aside, where it shows and the flow continues at once.
 * <p>
 * The {@code visible} value input is tested <em>per nearby player</em>: wire a condition into it and only
 * the players it passes for see the bubble.
 */
public final class BubbleNode extends GraphNode {
    /** Value input deciding, per player, whether that player sees this bubble. */
    public static final String VISIBLE = "visible";

    public static final MapCodec<BubbleNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            ComponentSerialization.CODEC.fieldOf("text").forGetter(BubbleNode::text),
            Codec.intRange(0, 20 * 60 * 5).optionalFieldOf("duration", 0).forGetter(BubbleNode::duration),
            Codec.floatRange(1, 128).optionalFieldOf("range", 32f).forGetter(BubbleNode::range),
            ResourceLocation.CODEC.optionalFieldOf("style").forGetter(BubbleNode::style),
            Codec.BOOL.optionalFieldOf("see_through", false).forGetter(BubbleNode::seeThrough)
    ).apply(i, BubbleNode::new));

    private final Component text;
    private final int duration;
    private final float range;
    private final Optional<ResourceLocation> style;
    private final boolean seeThrough;

    public BubbleNode(Common common, Component text, int duration, float range,
                      Optional<ResourceLocation> style, boolean seeThrough) {
        super(common);
        this.text = text;
        this.duration = duration;
        this.range = range;
        this.style = style;
        this.seeThrough = seeThrough;
    }

    public static BubbleNode of(String id, Component text) {
        return new BubbleNode(Common.of(id), text, 0, 32f, Optional.empty(), false);
    }

    public Component text() { return text; }
    /** Ticks the bubble stays up; 0 = derive it from the text length. */
    public int duration() { return duration; }
    /** Blocks within which players see it. */
    public float range() { return range; }
    /** Style id whose {@code bubble} section draws this one; empty uses the NPC's dialog style. */
    public Optional<ResourceLocation> style() { return style; }
    /** Draw through blocks. Off by default: a bubble behind a wall should be hidden by it. */
    public boolean seeThrough() { return seeThrough; }

    /** The duration actually used: the configured one, or ~3-10s scaled to the text length. */
    public int effectiveDuration() {
        return duration > 0 ? duration : Mth.clamp(40 + text.getString().length() * 2, 60, 200);
    }

    public BubbleNode withText(Component text) { return new BubbleNode(common, text, duration, range, style, seeThrough); }
    public BubbleNode withDuration(int duration) { return new BubbleNode(common, text, duration, range, style, seeThrough); }
    public BubbleNode withRange(float range) { return new BubbleNode(common, text, duration, range, style, seeThrough); }
    public BubbleNode withStyle(Optional<ResourceLocation> style) { return new BubbleNode(common, text, duration, range, style, seeThrough); }
    public BubbleNode withSeeThrough(boolean seeThrough) { return new BubbleNode(common, text, duration, range, style, seeThrough); }

    @Override
    public List<PortDef> ports() {
        return List.of(PortDef.flowIn(PortDef.IN), PortDef.boolIn(VISIBLE, true), PortDef.flowOut(PortDef.NEXT));
    }

    @Override
    public NodeType<?> type() { return NodeTypes.BUBBLE; }

    @Override
    public BubbleNode withPos(NodePos pos) { return new BubbleNode(common.withPos(pos), text, duration, range, style, seeThrough); }

    @Override
    public BubbleNode withId(String id) { return new BubbleNode(common.withId(id), text, duration, range, style, seeThrough); }
}
