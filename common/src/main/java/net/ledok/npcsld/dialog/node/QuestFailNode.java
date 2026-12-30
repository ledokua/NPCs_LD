package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;
import net.ledok.npcsld.util.Codecs;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;

/**
 * Fails a quest under way: a refusal, a betrayal, a promise broken. A quest the player does not have is left alone.
 * {@code text} is what the journal says of it, {@code reputation} whose regard it costs.
 */
public final class QuestFailNode extends QuestNode {
    public static final MapCodec<QuestFailNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            QUEST_ID.fieldOf("quest").forGetter(QuestNode::quest),
            Codecs.TEXT.optionalFieldOf("text", Component.empty()).forGetter(QuestFailNode::text),
            Codec.unboundedMap(ResourceLocation.CODEC, Codec.INT).optionalFieldOf("reputation", Map.of()).forGetter(QuestFailNode::reputation)
    ).apply(i, QuestFailNode::new));

    public static final List<PortDef> PORTS = List.of(PortDef.flowIn(PortDef.IN), PortDef.flowOut(PortDef.NEXT));

    private final Component text;
    private final Map<ResourceLocation, Integer> reputation;

    public QuestFailNode(Common common, String quest, Component text, Map<ResourceLocation, Integer> reputation) {
        super(common, quest);
        this.text = text;
        this.reputation = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(reputation));
    }

    public Component text() { return text; }
    public Map<ResourceLocation, Integer> reputation() { return reputation; }

    public QuestFailNode withText(Component v) { return new QuestFailNode(common, quest, v, reputation); }
    public QuestFailNode withReputation(Map<ResourceLocation, Integer> v) { return new QuestFailNode(common, quest, text, v); }

    @Override public QuestFailNode withQuest(String v) { return new QuestFailNode(common, v, text, reputation); }
    @Override public NodeType<?> type() { return NodeTypes.QUEST_FAIL; }
    @Override public QuestFailNode withPos(NodePos pos) { return new QuestFailNode(common.withPos(pos), quest, text, reputation); }
    @Override public QuestFailNode withId(String id) { return new QuestFailNode(common.withId(id), quest, text, reputation); }
}
