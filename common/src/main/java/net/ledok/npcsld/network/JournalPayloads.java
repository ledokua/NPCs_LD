package net.ledok.npcsld.network;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.quest.JournalEntry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.world.item.ItemStack;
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

    /** S2C: show the journal ({@code /npcs_ld journal}). */
    public record Open() implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(NpcsLd.id("journal_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> STREAM_CODEC = StreamCodec.unit(new Open());

        @Override
        public Type<Open> type() { return TYPE; }
    }

    /** S2C: a quest came to its end. @param text what came of it; may be empty */
    public record Notice(boolean completed, Component title, Component text, ItemStack icon) implements CustomPacketPayload {
        public static final Type<Notice> TYPE = new Type<>(NpcsLd.id("quest_notice"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Notice> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Notice::completed, ComponentSerialization.TRUSTED_STREAM_CODEC, Notice::title,
                ComponentSerialization.TRUSTED_STREAM_CODEC, Notice::text, ItemStack.OPTIONAL_STREAM_CODEC, Notice::icon, Notice::new);

        @Override
        public Type<Notice> type() { return TYPE; }
    }
}
