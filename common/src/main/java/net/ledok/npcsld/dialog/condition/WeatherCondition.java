package net.ledok.npcsld.dialog.condition;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;


/** True when the weather in the player's world matches (thunder counts as rain too). */
public record WeatherCondition(Kind kind) implements Condition {
    public enum Kind {
        CLEAR, RAIN, THUNDER;
        public static final Codec<Kind> CODEC = Codecs.lowercaseEnum(Kind.class);
    }

    public static final MapCodec<WeatherCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Kind.CODEC.optionalFieldOf("weather", Kind.RAIN).forGetter(WeatherCondition::kind)
    ).apply(i, WeatherCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.WEATHER; }

    @Override
    public boolean test(DialogContext ctx) {
        var level = ctx.player().level();
        return switch (kind) {
            case THUNDER -> level.isThundering();
            case RAIN -> level.isRaining();
            case CLEAR -> !level.isRaining();
        };
    }
}
