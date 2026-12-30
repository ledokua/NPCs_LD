package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.quest.QuestEngine;
import net.ledok.npcsld.util.Codecs;

import java.util.Optional;

/**
 * How things stand with a quest. {@code step}, {@code outcome} and {@code objective} narrow it further; whatever is left
 * out does not matter.
 *
 * @param step      the player is in exactly this step
 * @param outcome   it was completed with this ending
 * @param objective the objective with this {@code id} was done, in whichever step it stood
 */
public record QuestCondition(String quest, State state, Optional<Integer> step, Optional<String> outcome,
                             Optional<String> objective) implements Condition {
    public enum State {
        /** Whatever: for asking about the step, the outcome or the objective alone. */
        ANY,
        /** It can be taken now. */
        AVAILABLE,
        /** It is not under way and cannot be taken: something is missing, or it is over. */
        LOCKED,
        /** Taken and not over. */
        ACTIVE,
        /** Taken, and it can be handed in. */
        READY,
        COMPLETED,
        FAILED;
        public static final Codec<State> CODEC = Codecs.lowercaseEnum(State.class);
    }

    public static final MapCodec<QuestCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("quest").forGetter(QuestCondition::quest),
            State.CODEC.optionalFieldOf("state", State.ANY).forGetter(QuestCondition::state),
            Codec.INT.optionalFieldOf("step").forGetter(QuestCondition::step),
            Codec.STRING.optionalFieldOf("outcome").forGetter(QuestCondition::outcome),
            Codec.STRING.optionalFieldOf("objective").forGetter(QuestCondition::objective)
    ).apply(i, QuestCondition::new));

    public static QuestCondition of(String quest, State state) {
        return new QuestCondition(quest, state, Optional.empty(), Optional.empty(), Optional.empty());
    }

    @Override
    public ConditionType<?> type() { return ConditionTypes.QUEST; }

    @Override
    public boolean test(DialogContext ctx) { return QuestEngine.test(ctx.player(), this); }
}
