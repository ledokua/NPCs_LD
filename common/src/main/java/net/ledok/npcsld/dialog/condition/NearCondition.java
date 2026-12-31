package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.quest.QuestPlaces;
import net.ledok.npcsld.quest.QuestTarget;

/** The player is at a place, or beside an NPC: within the target's {@code radius} of it, in its dimension. */
public record NearCondition(QuestTarget at) implements Condition {
    public static final MapCodec<NearCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            QuestTarget.CODEC.fieldOf("at").forGetter(NearCondition::at)
    ).apply(i, NearCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.NEAR; }

    @Override
    public boolean test(DialogContext ctx) { return QuestPlaces.near(ctx.player(), at); }
}
