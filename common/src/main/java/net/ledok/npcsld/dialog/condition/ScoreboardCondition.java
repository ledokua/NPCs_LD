package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;

/** True when the player's score in an objective is within the range (a missing score counts as 0). */
public record ScoreboardCondition(String objective, int min, int max) implements Condition {
    public static final MapCodec<ScoreboardCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("objective").forGetter(ScoreboardCondition::objective),
            Codec.INT.optionalFieldOf("min", 0).forGetter(ScoreboardCondition::min),
            Codec.INT.optionalFieldOf("max", Integer.MAX_VALUE).forGetter(ScoreboardCondition::max)
    ).apply(i, ScoreboardCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.SCOREBOARD; }

    @Override
    public boolean test(DialogContext ctx) {
        var player = ctx.player();
        var scoreboard = player.getScoreboard();
        var obj = scoreboard.getObjective(objective);
        if (obj == null) return false;
        var info = scoreboard.getPlayerScoreInfo(player, obj);
        int v = info == null ? 0 : info.value();
        return v >= min && v <= max;
    }
}
