package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;

/**
 * True in a window of the day-night cycle (0-23999 ticks; 0 = sunrise, 6000 = noon, 13000 = night).
 * When {@code from > to} the window wraps midnight: 13000..23000 = night.
 */
public record TimeCondition(int from, int to) implements Condition {
    public static final MapCodec<TimeCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.intRange(0, 23999).optionalFieldOf("from", 0).forGetter(TimeCondition::from),
            Codec.intRange(0, 23999).optionalFieldOf("to", 12000).forGetter(TimeCondition::to)
    ).apply(i, TimeCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.TIME; }

    @Override
    public boolean test(DialogContext ctx) {
        long t = ctx.player().level().getDayTime() % 24000;
        return from <= to ? t >= from && t <= to : t >= from || t <= to;
    }
}
