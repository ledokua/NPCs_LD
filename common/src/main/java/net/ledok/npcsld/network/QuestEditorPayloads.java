package net.ledok.npcsld.network;

import net.ledok.npcsld.NpcsLd;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * What the editor needs to know of quests and reputation beyond the open graph. All of it is JSON in the same shape the
 * files have, so one pair of packets carries every subject; see {@code QuestEditorServer} for the subjects.
 */
public final class QuestEditorPayloads {
    private QuestEditorPayloads() {}

    public static final int MAX_JSON = 900_000;

    /** C2S. @param id what it is about, when the subject has many; may be empty */
    public record Ask(String what, String id, String json) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = new Type<>(NpcsLd.id("quest_editor_ask"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Ask> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), Ask::what, ByteBufCodecs.stringUtf8(256), Ask::id,
                ByteBufCodecs.stringUtf8(MAX_JSON), Ask::json, Ask::new);

        @Override
        public Type<Ask> type() { return TYPE; }
    }

    /** S2C. {@code what} is the subject asked for, or {@code message} for a line of text to show the author. */
    public record Answer(String what, String json) implements CustomPacketPayload {
        public static final Type<Answer> TYPE = new Type<>(NpcsLd.id("quest_editor_answer"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Answer> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), Answer::what, ByteBufCodecs.stringUtf8(MAX_JSON), Answer::json, Answer::new);

        @Override
        public Type<Answer> type() { return TYPE; }
    }
}
