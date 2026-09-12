package net.ledok.npcsld.dialog.action;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;


/**
 * One action for all flag math: set / clear a flag, or add / subtract treating it as a number
* (a missing flag counts as 0 — perfect for counters like "carrots_delivered").
 */
public record FlagOpAction(Op op, String key, String value) implements Action {
    public enum Op {
        SET, ADD, SUBTRACT, CLEAR;
        public static final Codec<Op> CODEC = Codecs.lowercaseEnum(Op.class);
    }

    public static final MapCodec<FlagOpAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Op.CODEC.optionalFieldOf("op", Op.SET).forGetter(FlagOpAction::op),
            Codec.STRING.fieldOf("key").forGetter(FlagOpAction::key),
            Codec.STRING.optionalFieldOf("value", "true").forGetter(FlagOpAction::value)
    ).apply(i, FlagOpAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.FLAG; }

    @Override
    public void execute(DialogContext ctx) {
        switch (op) {
            case SET -> ctx.flags().set(key, value);
            case CLEAR -> ctx.flags().clear(key);
            case ADD, SUBTRACT -> {
                double current = ctx.flags().get(key).map(FlagOpAction::num).orElse(0d);
                double delta = num(value);
                double next = op == Op.ADD ? current + delta : current - delta;
                ctx.flags().set(key, next == Math.rint(next) ? String.valueOf((long) next) : String.valueOf(next));
            }
        }
    }

    private static double num(String s) {
        try { return Double.parseDouble(s.trim()); } catch (NumberFormatException e) { return 0; }
    }
}
