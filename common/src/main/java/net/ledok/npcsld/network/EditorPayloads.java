package net.ledok.npcsld.network;

import net.ledok.npcsld.NpcsLd;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Editor protocol. Graphs travel as JSON text (the same bytes that live on disk). */
public final class EditorPayloads {
    private EditorPayloads() {}

    /**
     * S2C: open the graph editor on this dialog. {@code npcEntityId} is -1 when opened by command; {@code version} says what
     * the dialog is like now, to be sent back with {@link Save}.
     */
    public record Open(ResourceLocation dialogId, String graphJson, int npcEntityId, int version) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(NpcsLd.id("editor_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, Open::dialogId,
                ByteBufCodecs.stringUtf8(1 << 20), Open::graphJson,
                ByteBufCodecs.INT, Open::npcEntityId,
                ByteBufCodecs.INT, Open::version,
                Open::new);

        @Override public Type<Open> type() { return TYPE; }
    }

    /**
     * C2S: write a graph to the server's local folders ({@code world:} / {@code config:}). {@code version} is the one the
     * author's work began from (0: there was no such dialog); if the dialog is another by now, nothing is written.
     */
    public record Save(ResourceLocation dialogId, String graphJson, int npcEntityId, int version) implements CustomPacketPayload {
        public static final Type<Save> TYPE = new Type<>(NpcsLd.id("editor_save"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Save> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, Save::dialogId,
                ByteBufCodecs.stringUtf8(1 << 20), Save::graphJson,
                ByteBufCodecs.INT, Save::npcEntityId,
                ByteBufCodecs.INT, Save::version,
                Save::new);

        @Override public Type<Save> type() { return TYPE; }
    }

    /**
     * C2S: the editor's "extract text to lang key" — write {@code key = value} into
     * {@code config/npcs_ld/lang/en_us.json} on the server, so the author can copy that file into other
     * locales and translate. The value keeps placeholders ({@code {npc}}, ...) and {@code &}-codes raw;
     * both resolve when the key is shown. The reply lands in chat.
     */
    public record ExtractLang(String key, String value) implements CustomPacketPayload {
        public static final Type<ExtractLang> TYPE = new Type<>(NpcsLd.id("editor_extract_lang"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ExtractLang> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), ExtractLang::key,
                ByteBufCodecs.stringUtf8(1 << 16), ExtractLang::value,
                ExtractLang::new);

        @Override public Type<ExtractLang> type() { return TYPE; }
    }

    /** C2S: ask the server to (re)open the editor on another dialog (the menu's Load…). */
    public record RequestOpen(ResourceLocation dialogId, int npcEntityId) implements CustomPacketPayload {
        public static final Type<RequestOpen> TYPE = new Type<>(NpcsLd.id("editor_request_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestOpen> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, RequestOpen::dialogId,
                ByteBufCodecs.INT, RequestOpen::npcEntityId,
                RequestOpen::new);

        @Override public Type<RequestOpen> type() { return TYPE; }
    }

    /** C2S: ask for the ids of every loaded dialog (fills the Load… list). */
    public record RequestDialogList() implements CustomPacketPayload {
        public static final Type<RequestDialogList> TYPE = new Type<>(NpcsLd.id("editor_request_list"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestDialogList> STREAM_CODEC =
                StreamCodec.unit(new RequestDialogList());

        @Override public Type<RequestDialogList> type() { return TYPE; }
    }

    /** S2C: ids of every loaded dialog, writable ({@code world:} / {@code config:}) first. */
    public record DialogList(java.util.List<String> ids) implements CustomPacketPayload {
        public static final Type<DialogList> TYPE = new Type<>(NpcsLd.id("editor_dialog_list"));
        public static final StreamCodec<RegistryFriendlyByteBuf, DialogList> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), DialogList::ids,
                DialogList::new);

        @Override public Type<DialogList> type() { return TYPE; }
    }

    /** C2S: ask for the server's npc_lang translations in this player's language (the {t:} picker and preview). */
    public record RequestLang() implements CustomPacketPayload {
        public static final Type<RequestLang> TYPE = new Type<>(NpcsLd.id("editor_request_lang"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestLang> STREAM_CODEC =
                StreamCodec.unit(new RequestLang());

        @Override public Type<RequestLang> type() { return TYPE; }
    }

    /**
     * S2C: one chunk of the server's npc_lang table for the requesting player, as parallel key and value lists.
     * {@code first} starts a table and {@code last} completes it; a table is always at least one chunk.
     */
    public record LangTable(java.util.List<String> keys, java.util.List<String> values, boolean first, boolean last)
            implements CustomPacketPayload {
        public static final int MAX_KEY = 256;
        public static final int MAX_VALUE = 1 << 16;
        public static final Type<LangTable> TYPE = new Type<>(NpcsLd.id("editor_lang_table"));
        public static final StreamCodec<RegistryFriendlyByteBuf, LangTable> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(MAX_KEY).apply(ByteBufCodecs.list()), LangTable::keys,
                ByteBufCodecs.stringUtf8(MAX_VALUE).apply(ByteBufCodecs.list()), LangTable::values,
                ByteBufCodecs.BOOL, LangTable::first,
                ByteBufCodecs.BOOL, LangTable::last,
                LangTable::new);

        @Override public Type<LangTable> type() { return TYPE; }
    }

    /**
     * C2S: save a one-file NPC preset — the NPC's appearance plus its dialogs. {@code graphJson} is the graph
     * currently in the editor (possibly unsaved) under {@code dialogId}; referenced dialogs are added server-side.
     */
    public record SaveNpcPreset(int npcEntityId, ResourceLocation dialogId, String graphJson, String presetName)
            implements CustomPacketPayload {
        public static final Type<SaveNpcPreset> TYPE = new Type<>(NpcsLd.id("npc_preset_save"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SaveNpcPreset> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.INT, SaveNpcPreset::npcEntityId,
                ResourceLocation.STREAM_CODEC, SaveNpcPreset::dialogId,
                ByteBufCodecs.stringUtf8(1 << 20), SaveNpcPreset::graphJson,
                ByteBufCodecs.stringUtf8(256), SaveNpcPreset::presetName,
                SaveNpcPreset::new);

        @Override public Type<SaveNpcPreset> type() { return TYPE; }
    }

    /**
     * C2S: put a copy of the sender's inventory stack {@code invIndex} into an NPC equipment slot
     * ({@code invIndex} -1 clears; any item may go into any slot). {@code slot} is an
     * {@link net.minecraft.world.entity.EquipmentSlot} ordinal; requires operator level 2.
     */
    public record SetNpcSlot(int npcEntityId, int slot, int invIndex) implements CustomPacketPayload {
        public static final Type<SetNpcSlot> TYPE = new Type<>(NpcsLd.id("npc_set_slot"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SetNpcSlot> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.INT, SetNpcSlot::npcEntityId,
                ByteBufCodecs.INT, SetNpcSlot::slot,
                ByteBufCodecs.INT, SetNpcSlot::invIndex,
                SetNpcSlot::new);

        @Override public Type<SetNpcSlot> type() { return TYPE; }
    }

    /** C2S: replace an NPC's data (JSON via {@code NpcData.CODEC}); requires operator level 2. */
    public record UpdateNpc(int npcEntityId, String npcDataJson) implements CustomPacketPayload {
        public static final Type<UpdateNpc> TYPE = new Type<>(NpcsLd.id("npc_update"));
        public static final StreamCodec<RegistryFriendlyByteBuf, UpdateNpc> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.INT, UpdateNpc::npcEntityId,
                ByteBufCodecs.stringUtf8(1 << 16), UpdateNpc::npcDataJson,
                UpdateNpc::new);

        @Override public Type<UpdateNpc> type() { return TYPE; }
    }

    /**
     * S2C: outcome of a save. {@code version} is what the dialog is like now; not {@code ok} and {@code changed}: somebody
     * else saved it in the meantime, so the author has to say whether theirs is to take its place.
     */
    public record SaveResult(ResourceLocation dialogId, boolean ok, String message, int version, boolean changed) implements CustomPacketPayload {
        public static final Type<SaveResult> TYPE = new Type<>(NpcsLd.id("editor_save_result"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SaveResult> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, SaveResult::dialogId,
                ByteBufCodecs.BOOL, SaveResult::ok,
                ByteBufCodecs.STRING_UTF8, SaveResult::message,
                ByteBufCodecs.INT, SaveResult::version,
                ByteBufCodecs.BOOL, SaveResult::changed,
                SaveResult::new);

        @Override public Type<SaveResult> type() { return TYPE; }
    }
}
