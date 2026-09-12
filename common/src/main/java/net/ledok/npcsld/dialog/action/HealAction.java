package net.ledok.npcsld.dialog.action;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;

/**
 * Heals or hurts the player by a percentage of max or current health. Damage lands as magic (ignores
 * armor, so "the curse takes half your strength" costs what the dialog says) and can kill — 100% of
 * current HP is lethal by design; use a smaller percent for a scare.
 */
public record HealAction(Mode mode, float percent, Of of) implements Action {
    public enum Mode {
        HEAL, DAMAGE;
        public static final Codec<Mode> CODEC = Codecs.lowercaseEnum(Mode.class);
    }

    public enum Of {
        MAX_HP, CURRENT_HP;
        public static final Codec<Of> CODEC = Codecs.lowercaseEnum(Of.class);
    }

    public static final MapCodec<HealAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Mode.CODEC.optionalFieldOf("mode", Mode.HEAL).forGetter(HealAction::mode),
            Codec.floatRange(0, 10000).fieldOf("percent").forGetter(HealAction::percent),
            Of.CODEC.optionalFieldOf("of", Of.MAX_HP).forGetter(HealAction::of)
    ).apply(i, HealAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.HEAL; }

    @Override
    public void execute(DialogContext ctx) {
        var player = ctx.player();
        float base = of == Of.MAX_HP ? player.getMaxHealth() : player.getHealth();
        float amount = base * (percent / 100f);
        if (amount <= 0) return;
        if (mode == Mode.HEAL) player.heal(amount);
        else player.hurt(player.damageSources().magic(), amount);
    }
}
