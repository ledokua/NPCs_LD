package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.reputation.Reputations;
import net.ledok.npcsld.util.Codecs;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;

/**
 * Raises ({@code add}, a negative {@code amount} lowers) or fixes ({@code set}) what somebody thinks of the player.
 * Without a {@code reputation} it is the one of the NPC being talked to. An added amount reaches its rivals and friends
 * too, unless {@code ties} is false.
 */
public record ReputationAction(Optional<ResourceLocation> reputation, Op op, int amount, boolean ties) implements Action {
    public enum Op {
        ADD, SET;
        public static final Codec<Op> CODEC = Codecs.lowercaseEnum(Op.class);
    }

    public static final MapCodec<ReputationAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.optionalFieldOf("reputation").forGetter(ReputationAction::reputation),
            Op.CODEC.optionalFieldOf("op", Op.ADD).forGetter(ReputationAction::op),
            Codec.INT.fieldOf("amount").forGetter(ReputationAction::amount),
            Codec.BOOL.optionalFieldOf("ties", true).forGetter(ReputationAction::ties)
    ).apply(i, ReputationAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.REPUTATION; }

    @Override
    public void execute(DialogContext ctx) {
        ResourceLocation id = Reputations.resolve(reputation, ctx).orElse(null);
        if (id == null) return;
        if (op == Op.SET) Reputations.set(ctx.player(), id, amount);
        else Reputations.add(ctx.player(), id, amount, ties);
    }
}
