package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;

/** True when the player's experience level is within the range (inclusive). */
public record XpLevelCondition(int min, int max) implements Condition {
    public static final MapCodec<XpLevelCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.INT.optionalFieldOf("min", 0).forGetter(XpLevelCondition::min),
            Codec.INT.optionalFieldOf("max", Integer.MAX_VALUE).forGetter(XpLevelCondition::max)
    ).apply(i, XpLevelCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.XP_LEVEL; }

    @Override
    public boolean test(DialogContext ctx) {
        int lvl = ctx.player().experienceLevel;
        return lvl >= min && lvl <= max;
    }
}
