package net.ledok.npcsld.dialog.action;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;


/** Plays a sound at the NPC or at the player — audible to everyone nearby, or to the player alone. */
public record PlaySoundAction(ResourceLocation sound, float volume, float pitch, At at, Hearers hearers) implements Action {
    public enum At {
        NPC, PLAYER;
        public static final Codec<At> CODEC = Codecs.lowercaseEnum(At.class);
    }

    public enum Hearers {
        EVERYONE, PLAYER;
        public static final Codec<Hearers> CODEC = Codecs.lowercaseEnum(Hearers.class);
    }

    public static final MapCodec<PlaySoundAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.fieldOf("sound").forGetter(PlaySoundAction::sound),
            Codec.floatRange(0, 10).optionalFieldOf("volume", 1f).forGetter(PlaySoundAction::volume),
            Codec.floatRange(0.5f, 2f).optionalFieldOf("pitch", 1f).forGetter(PlaySoundAction::pitch),
            At.CODEC.optionalFieldOf("at", At.NPC).forGetter(PlaySoundAction::at),
            Hearers.CODEC.optionalFieldOf("hearers", Hearers.EVERYONE).forGetter(PlaySoundAction::hearers)
    ).apply(i, PlaySoundAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.PLAY_SOUND; }

    @Override
    public void execute(DialogContext ctx) {
        var player = ctx.player();
        var target = at == At.NPC && ctx.npc() != null ? ctx.npc() : player;
        // Variable-range event: any sound id works, registered or from resource packs (like /playsound).
        SoundEvent event = SoundEvent.createVariableRangeEvent(sound);
        if (hearers == Hearers.PLAYER) {
            player.connection.send(new ClientboundSoundPacket(Holder.direct(event), SoundSource.NEUTRAL,
                    target.getX(), target.getY(), target.getZ(), volume, pitch, player.getRandom().nextLong()));
        } else {
            player.serverLevel().playSound(null, target.getX(), target.getY(), target.getZ(),
                    event, SoundSource.NEUTRAL, volume, pitch);
        }
    }
}
