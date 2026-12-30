package net.ledok.npcsld.network;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.quest.JournalEntry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Optional;

/** The quest journal's packets. */
public final class JournalPayloads {
    private JournalPayloads() {}

    /**
     * S2C: what changed in the quests one source shows this player.
     *
     * @param order   every quest of the source, in order; empty when that is as it was
     * @param changed the quests that are new or differ
     */
    public record Entries(ResourceLocation source, Optional<List<ResourceLocation>> order, List<JournalEntry> changed) implements CustomPacketPayload {
        public static final Type<Entries> TYPE = new Type<>(NpcsLd.id("journal"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Entries> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, Entries::source,
                ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC.apply(ByteBufCodecs.list())), Entries::order,
                JournalEntry.STREAM_CODEC.apply(ByteBufCodecs.list()), Entries::changed, Entries::new);

        @Override
        public Type<Entries> type() { return TYPE; }
    }
}
