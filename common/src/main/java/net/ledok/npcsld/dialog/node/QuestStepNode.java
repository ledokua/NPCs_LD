package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;
import net.ledok.npcsld.quest.QuestStage;

import java.util.List;

/**
 * Brings a quest under way to a step and says what is to be done in it. A quest the player does not have, and one that is
 * further already (unless {@code back} is set), is left as it is; flow goes on through {@code next} either way.
 */
public final class QuestStepNode extends QuestNode {
    public static final MapCodec<QuestStepNode> CODEC = noticingGaps(RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            QUEST_ID.fieldOf("quest").forGetter(QuestNode::quest),
            Codec.intRange(FIRST_STEP, MAX_STEP).fieldOf("step").forGetter(QuestStepNode::step),
            Codec.BOOL.optionalFieldOf("back", false).forGetter(QuestStepNode::back),
            QuestStage.CODEC.forGetter(QuestStepNode::stage)
    ).apply(i, QuestStepNode::new)));

    public static final List<PortDef> PORTS = List.of(PortDef.flowIn(PortDef.IN), PortDef.flowOut(PortDef.NEXT), PortDef.flowOut(ADVANCED));

    private final int step;
    private final boolean back;
    private final QuestStage stage;

    public QuestStepNode(Common common, String quest, int step, boolean back, QuestStage stage) {
        super(common, quest);
        this.step = step;
        this.back = back;
        this.stage = stage;
    }

    public int step() { return step; }
    public boolean back() { return back; }
    public QuestStage stage() { return stage; }

    public QuestStepNode withStep(int v) { return new QuestStepNode(common, quest, v, back, stage); }
    public QuestStepNode withBack(boolean v) { return new QuestStepNode(common, quest, step, v, stage); }
    public QuestStepNode withStage(QuestStage v) { return new QuestStepNode(common, quest, step, back, v); }

    @Override public QuestStepNode withQuest(String v) { return new QuestStepNode(common, v, step, back, stage); }
    @Override public NodeType<?> type() { return NodeTypes.QUEST_STEP; }
    @Override public QuestStepNode withPos(NodePos pos) { return new QuestStepNode(common.withPos(pos), quest, step, back, stage); }
    @Override public QuestStepNode withId(String id) { return new QuestStepNode(common.withId(id), quest, step, back, stage); }
}
