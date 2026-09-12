package net.ledok.npcsld.dialog.action;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;


/** Teleports the player (or the NPC) to absolute coordinates in its current dimension. */
public record TeleportAction(Target target, double x, double y, double z) implements Action {
    public enum Target {
        PLAYER, NPC;
        public static final Codec<Target> CODEC = Codecs.lowercaseEnum(Target.class);
    }

    public static final MapCodec<TeleportAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Target.CODEC.optionalFieldOf("target", Target.PLAYER).forGetter(TeleportAction::target),
            Codec.DOUBLE.fieldOf("x").forGetter(TeleportAction::x),
            Codec.DOUBLE.fieldOf("y").forGetter(TeleportAction::y),
            Codec.DOUBLE.fieldOf("z").forGetter(TeleportAction::z)
    ).apply(i, TeleportAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.TELEPORT; }

    @Override
    public void execute(DialogContext ctx) {
        Entity e = target == Target.NPC ? ctx.npc() : ctx.player();
        if (e instanceof ServerPlayer sp) sp.teleportTo(sp.serverLevel(), x, y, z, sp.getYRot(), sp.getXRot());
        else if (e != null) e.teleportTo(x, y, z);
    }
}
