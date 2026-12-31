package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.quest.QuestCounter;
import net.ledok.npcsld.quest.QuestPlaces;
import net.ledok.npcsld.quest.QuestTarget;
import net.minecraft.server.level.ServerPlayer;

/**
 * Quest objective: stay at a place for {@code seconds}, alive. Leaving stops the clock, or with {@code reset} turns it back
 * to nothing, as dying always does.
 */
public record HoldCondition(QuestTarget at, int seconds, boolean reset) implements QuestCounter {
    public static final MapCodec<HoldCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            QuestTarget.CODEC.fieldOf("at").forGetter(HoldCondition::at),
            Codec.intRange(1, 36000).optionalFieldOf("seconds", 30).forGetter(HoldCondition::seconds),
            Codec.BOOL.optionalFieldOf("reset", false).forGetter(HoldCondition::reset)
    ).apply(i, HoldCondition::new));

    @Override public ConditionType<?> type() { return ConditionTypes.HOLD; }
    @Override public long goal() { return seconds * 20L; }
    @Override public int unit() { return 20; }
    @Override public long died(long count) { return 0; }

    @Override
    public long tick(ServerPlayer player, long count, int ticks) {
        if (player.isAlive() && !player.isSpectator() && QuestPlaces.near(player, at)) return count + ticks;
        return reset ? 0 : count;
    }
}
