package net.ledok.npcsld.dialog.action;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;


/** Gives (positive) or takes (negative) experience, in points or levels. */
public record XpAction(int amount, Unit unit) implements Action {
    public enum Unit {
        POINTS, LEVELS;
        public static final Codec<Unit> CODEC = Codecs.lowercaseEnum(Unit.class);
    }

    public static final MapCodec<XpAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.INT.fieldOf("amount").forGetter(XpAction::amount),
            Unit.CODEC.optionalFieldOf("unit", Unit.POINTS).forGetter(XpAction::unit)
    ).apply(i, XpAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.XP; }

    @Override
    public void execute(DialogContext ctx) {
        if (unit == Unit.LEVELS) ctx.player().giveExperienceLevels(amount);
        else ctx.player().giveExperiencePoints(amount);
    }
}
