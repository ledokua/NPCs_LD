package net.ledok.npcsld.network;

import net.ledok.npcsld.NpcsLd;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * What the editor needs to know of quests and reputation beyond the open graph. All of it is JSON in the same shape the
 * files have, so one pair of packets carries every subject; see {@code QuestEditorServer} for the subjects.
 */
public final class QuestEditorPayloads {
    private QuestEditorPayloads() {}

    public static final int MAX_JSON = 900_000;
    /** So many characters fit into one packet whatever they are: three bytes each, under the 1 MiB a packet may have. */
    public static final int MAX_PART = 300_000;

    /** C2S. @param id what it is about, when the subject has many; may be empty */
    public record Ask(String what, String id, String json) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = new Type<>(NpcsLd.id("quest_editor_ask"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Ask> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), Ask::what, ByteBufCodecs.stringUtf8(256), Ask::id,
                ByteBufCodecs.stringUtf8(MAX_JSON), Ask::json, Ask::new);

        @Override
        public Type<Ask> type() { return TYPE; }
    }

    /**
     * S2C: one part of an answer. {@code what} is the subject asked for, or {@code message} for a line of text to show the
     * author; {@code first} starts the JSON and {@code last} completes it.
     */
    public record Answer(String what, String json, boolean first, boolean last) implements CustomPacketPayload {
        public static final Type<Answer> TYPE = new Type<>(NpcsLd.id("quest_editor_answer"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Answer> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), Answer::what, ByteBufCodecs.stringUtf8(MAX_PART), Answer::json,
                ByteBufCodecs.BOOL, Answer::first, ByteBufCodecs.BOOL, Answer::last, Answer::new);

        /** An answer in as many parts as it takes, none cut through the middle of a character. */
        public static List<Answer> parts(String what, String json, int max) {
            List<Answer> out = new ArrayList<>();
            int from = 0;
            do {
                int to = Math.min(json.length(), from + max);
                if (to < json.length() && Character.isHighSurrogate(json.charAt(to - 1))) to--;
                out.add(new Answer(what, json.substring(from, to), from == 0, to == json.length()));
                from = to;
            } while (from < json.length());
            return out;
        }

        @Override
        public Type<Answer> type() { return TYPE; }
    }
}
