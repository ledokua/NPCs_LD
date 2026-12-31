package net.ledok.npcsld.dialog.condition;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.node.QuestNode;

import java.util.Optional;

/**
 * Tests a dialog flag. Without an op: true when the flag is set (and, if {@code value} is given, equals
 * it) — the original behavior. With an op, compares: equals / not equals as text, the ordered ops as
 * numbers (an unset flag counts as 0 there, and fails is_set / equals). A quest that is {@code completed} is past every
 * step, so there that word is larger than any number.
 */
public record FlagCondition(String key, Optional<String> value, Optional<Op> op) implements Condition {
    public enum Op {
        IS_SET, EQUALS, NOT_EQUALS, GREATER, GREATER_EQ, LESS, LESS_EQ;
        public static final Codec<Op> CODEC = Codecs.lowercaseEnum(Op.class);
    }

    public static final MapCodec<FlagCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("key").forGetter(FlagCondition::key),
            Codec.STRING.optionalFieldOf("value").forGetter(FlagCondition::value),
            Op.CODEC.optionalFieldOf("op").forGetter(FlagCondition::op)
    ).apply(i, FlagCondition::new));

    public FlagCondition(String key, Optional<String> value) { this(key, value, Optional.empty()); }

    public static FlagCondition isSet(String key) { return new FlagCondition(key, Optional.empty()); }

    /** The op actually applied: explicit, else equals when a value is given, else is-set. */
    public Op effectiveOp() { return op.orElse(value.isPresent() ? Op.EQUALS : Op.IS_SET); }

    @Override
    public ConditionType<?> type() { return ConditionTypes.FLAG; }

    @Override
    public boolean test(DialogContext ctx) {
        Optional<String> actual = ctx.flags().get(key);
        String want = value.orElse("");
        return switch (effectiveOp()) {
            case IS_SET -> actual.isPresent();
            case EQUALS -> actual.filter(want::equals).isPresent();
            case NOT_EQUALS -> actual.filter(want::equals).isEmpty();
            case GREATER -> num(actual) > num(want);
            case GREATER_EQ -> num(actual) >= num(want);
            case LESS -> num(actual) < num(want);
            case LESS_EQ -> num(actual) <= num(want);
        };
    }

    private static double num(Optional<String> s) { return s.map(FlagCondition::num).orElse(0d); }

    static double num(String s) {
        if (s.equals(QuestNode.COMPLETED)) return Double.POSITIVE_INFINITY;
        try { return Double.parseDouble(s.trim()); } catch (NumberFormatException e) { return 0; }
    }
}
