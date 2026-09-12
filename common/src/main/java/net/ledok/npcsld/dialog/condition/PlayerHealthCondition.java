package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;

/** Player health as a percentage of max health within {@code [min, max]}. */
public record PlayerHealthCondition(float minPercent, float maxPercent) implements Condition {
    public static final MapCodec<PlayerHealthCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.FLOAT.optionalFieldOf("min", 0f).forGetter(PlayerHealthCondition::minPercent),
            Codec.FLOAT.optionalFieldOf("max", 100f).forGetter(PlayerHealthCondition::maxPercent)
    ).apply(i, PlayerHealthCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.PLAYER_HEALTH; }

    @Override
    public boolean test(DialogContext ctx) {
        var p = ctx.player();
        float pct = p.getMaxHealth() <= 0 ? 0 : p.getHealth() / p.getMaxHealth() * 100f;
        return pct >= minPercent && pct <= maxPercent;
    }
}
