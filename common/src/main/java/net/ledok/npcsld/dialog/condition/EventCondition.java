package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.quest.QuestCounter;

/**
 * Quest objective: something nobody but the maker knows about happened {@code amount} times. It is told by the
 * {@code quest_event} action, by {@code /npcs_ld quests event}, or by another mod through {@code Quests.event}.
 */
public record EventCondition(String event, int amount) implements QuestCounter {
    public static final MapCodec<EventCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("event").forGetter(EventCondition::event),
            Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(EventCondition::amount)
    ).apply(i, EventCondition::new));

    @Override public ConditionType<?> type() { return ConditionTypes.EVENT; }
    @Override public long goal() { return amount; }

    @Override
    public long event(String event, int times, long count) {
        return event.equals(this.event) ? Math.max(0, count + times) : count;
    }
}
