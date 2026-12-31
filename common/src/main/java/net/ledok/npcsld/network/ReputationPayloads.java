package net.ledok.npcsld.network;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.reputation.Reputation;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** What players are told of their standing with people. */
public final class ReputationPayloads {
    private ReputationPayloads() {}

    private static final StreamCodec<RegistryFriendlyByteBuf, Reputation.Level> LEVEL = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Reputation.Level::id, ByteBufCodecs.VAR_INT, Reputation.Level::at,
            ComponentSerialization.TRUSTED_STREAM_CODEC, Reputation.Level::title, ByteBufCodecs.INT, Reputation.Level::color,
            Reputation.Level::new);

    /**
     * One reputation as its player sees it.
     *
     * @param numbers false: the points are for the bar alone, not to be printed
     * @param change  by how much it has just moved; 0 when this is no news
     */
    public record Standing(ResourceLocation id, Component title, Component description, ItemStack icon, int points, int min, int max,
                           List<Reputation.Level> levels, boolean numbers, int change) {
        static final StreamCodec<RegistryFriendlyByteBuf, Standing> STREAM_CODEC = StreamCodec.of((b, s) -> {
            ResourceLocation.STREAM_CODEC.encode(b, s.id);
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, s.title);
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, s.description);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(b, s.icon);
            b.writeVarInt(s.points);
            b.writeVarInt(s.min);
            b.writeVarInt(s.max);
            LEVEL.apply(ByteBufCodecs.list()).encode(b, s.levels);
            b.writeBoolean(s.numbers);
            b.writeVarInt(s.change);
        }, b -> new Standing(ResourceLocation.STREAM_CODEC.decode(b), ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b),
                ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b), ItemStack.OPTIONAL_STREAM_CODEC.decode(b),
                b.readVarInt(), b.readVarInt(), b.readVarInt(), LEVEL.apply(ByteBufCodecs.list()).decode(b), b.readBoolean(), b.readVarInt()));

        /** The place of a player with {@code points} among the levels; -1 without levels. */
        public int levelAt(int points) {
            int at = levels.isEmpty() ? -1 : 0;
            for (int i = 0; i < levels.size(); i++) if (points >= levels.get(i).at()) at = i;
            return at;
        }
    }

    /** S2C. @param all these are all there are, not only the ones that moved */
    public record Standings(boolean all, List<Standing> standings) implements CustomPacketPayload {
        public static final Type<Standings> TYPE = new Type<>(NpcsLd.id("standings"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Standings> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Standings::all, Standing.STREAM_CODEC.apply(ByteBufCodecs.list()), Standings::standings, Standings::new);

        @Override
        public Type<Standings> type() { return TYPE; }
    }
}
