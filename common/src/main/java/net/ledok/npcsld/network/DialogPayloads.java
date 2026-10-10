package net.ledok.npcsld.network;

import net.ledok.npcsld.NpcsLd;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Optional;

/**
 * Vanilla {@link CustomPacketPayload}s for the dialog protocol. Registered per loader; handled in common.
 * <p>
 * S2C: {@link Update} (show/refresh a dialog), {@link Close}. C2S: {@link Choose} (option index, or -1 to continue),
 * {@link CloseRequest}.
 * <p>
 * {@link Update#viewId()} names the line being shown and {@link Choose#viewId()} echoes it back, so an answer
 * to a line the server has already moved on from is discarded instead of skipping the next one.
 */
public final class DialogPayloads {
    private DialogPayloads() {}

    /** One selectable option as the client sees it. */
    public record OptionView(int index, Component text, boolean enabled) {
        public static final StreamCodec<RegistryFriendlyByteBuf, OptionView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, OptionView::index,
                ComponentSerialization.STREAM_CODEC, OptionView::text,
                ByteBufCodecs.BOOL, OptionView::enabled,
                OptionView::new);
    }

    /**
     * Everything the client needs to render the current dialog node.
     * <p>
     * The stream codec is written out by hand rather than built with {@code StreamCodec.composite}: vanilla
     * only provides composite overloads up to six components, and this record is already past that. Encode
     * and decode must stay in the same field order.
     *
     * @param autoContinueTicks ticks to wait after the text finishes before continuing on its own; 0 never does.
     * @param highlight         the screen part to spotlight while the line shows (a VectorLib node id), if any.
     */
    public record DialogView(Component speaker, Component text, List<OptionView> options, boolean canContinue,
                             Optional<ResourceLocation> style, Optional<String> presentation,
                             int autoContinueTicks, Optional<String> highlight) {
        public DialogView(Component speaker, Component text, List<OptionView> options, boolean canContinue,
                          Optional<ResourceLocation> style, Optional<String> presentation, int autoContinueTicks) {
            this(speaker, text, options, canContinue, style, presentation, autoContinueTicks, Optional.empty());
        }

        private static final StreamCodec<RegistryFriendlyByteBuf, List<OptionView>> OPTIONS =
                OptionView.STREAM_CODEC.apply(ByteBufCodecs.list());
        private static final StreamCodec<RegistryFriendlyByteBuf, Optional<ResourceLocation>> STYLE =
                ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC).cast();
        private static final StreamCodec<RegistryFriendlyByteBuf, Optional<String>> PRESENTATION =
                ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8).cast();

        public static final StreamCodec<RegistryFriendlyByteBuf, DialogView> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public void encode(RegistryFriendlyByteBuf buf, DialogView v) {
                ComponentSerialization.STREAM_CODEC.encode(buf, v.speaker());
                ComponentSerialization.STREAM_CODEC.encode(buf, v.text());
                OPTIONS.encode(buf, v.options());
                ByteBufCodecs.BOOL.encode(buf, v.canContinue());
                STYLE.encode(buf, v.style());
                PRESENTATION.encode(buf, v.presentation());
                ByteBufCodecs.VAR_INT.encode(buf, v.autoContinueTicks());
                PRESENTATION.encode(buf, v.highlight());
            }

            @Override
            public DialogView decode(RegistryFriendlyByteBuf buf) {
                return new DialogView(
                        ComponentSerialization.STREAM_CODEC.decode(buf),
                        ComponentSerialization.STREAM_CODEC.decode(buf),
                        OPTIONS.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf),
                        STYLE.decode(buf),
                        PRESENTATION.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        PRESENTATION.decode(buf));
            }
        };
    }

    /** @param viewId identifies the line being shown; {@link Choose#viewId()} must echo it. */
    public record Update(int sessionId, int npcEntityId, int viewId, DialogView view) implements CustomPacketPayload {
        public static final Type<Update> TYPE = new Type<>(NpcsLd.id("dialog_update"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Update> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Update::sessionId,
                ByteBufCodecs.INT, Update::npcEntityId,
                ByteBufCodecs.VAR_INT, Update::viewId,
                DialogView.STREAM_CODEC, Update::view,
                Update::new);

        @Override
        public Type<Update> type() { return TYPE; }
    }

    /** S2C: show a speech bubble above an NPC for a while (ambient dialogs; no session involved). */
    public record NpcBubble(int entityId, Component text, int durationTicks,
                            Optional<ResourceLocation> style, boolean seeThrough) implements CustomPacketPayload {
        public static final Type<NpcBubble> TYPE = new Type<>(NpcsLd.id("npc_bubble"));
        public static final StreamCodec<RegistryFriendlyByteBuf, NpcBubble> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.INT, NpcBubble::entityId,
                ComponentSerialization.STREAM_CODEC, NpcBubble::text,
                ByteBufCodecs.INT, NpcBubble::durationTicks,
                ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC).cast(), NpcBubble::style,
                ByteBufCodecs.BOOL, NpcBubble::seeThrough,
                NpcBubble::new);

        @Override public Type<NpcBubble> type() { return TYPE; }
    }

    /**
     * S2C: a {@code message} action's text for chat, the action bar or the title. The client resolves the {@code {t:}}
     * markers the server didn't know in its own language and strips sizes before vanilla shows it.
     */
    public record NpcMessage(Component text, net.ledok.npcsld.dialog.action.MessageAction.Display display) implements CustomPacketPayload {
        public static final Type<NpcMessage> TYPE = new Type<>(NpcsLd.id("npc_message"));
        public static final StreamCodec<RegistryFriendlyByteBuf, NpcMessage> STREAM_CODEC = StreamCodec.composite(
                ComponentSerialization.STREAM_CODEC, NpcMessage::text,
                ByteBufCodecs.VAR_INT.map(i -> net.ledok.npcsld.dialog.action.MessageAction.Display.values()[
                        Math.floorMod(i, net.ledok.npcsld.dialog.action.MessageAction.Display.values().length)], Enum::ordinal), NpcMessage::display,
                NpcMessage::new);

        @Override public Type<NpcMessage> type() { return TYPE; }
    }

    public record Close(int sessionId) implements CustomPacketPayload {
        public static final Type<Close> TYPE = new Type<>(NpcsLd.id("dialog_close"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Close> STREAM_CODEC =
                ByteBufCodecs.VAR_INT.map(Close::new, Close::sessionId).cast();

        @Override
        public Type<Close> type() { return TYPE; }
    }

    /** @param viewId the {@link Update#viewId()} this answers; a stale one is ignored by the server. */
    public record Choose(int sessionId, int viewId, int optionIndex) implements CustomPacketPayload {
        public static final int CONTINUE = -1;
        public static final Type<Choose> TYPE = new Type<>(NpcsLd.id("dialog_choose"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Choose> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Choose::sessionId,
                ByteBufCodecs.VAR_INT, Choose::viewId,
                ByteBufCodecs.INT, Choose::optionIndex,
                Choose::new);

        @Override
        public Type<Choose> type() { return TYPE; }
    }

    public record CloseRequest(int sessionId) implements CustomPacketPayload {
        public static final Type<CloseRequest> TYPE = new Type<>(NpcsLd.id("dialog_close_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CloseRequest> STREAM_CODEC =
                ByteBufCodecs.VAR_INT.map(CloseRequest::new, CloseRequest::sessionId).cast();

        @Override
        public Type<CloseRequest> type() { return TYPE; }
    }

    /** S2C: close whatever screen is open client-side (never the dialog's own screen) — the close_screen action. */
    public record CloseScreen() implements CustomPacketPayload {
        public static final Type<CloseScreen> TYPE = new Type<>(NpcsLd.id("close_screen"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CloseScreen> STREAM_CODEC =
                StreamCodec.unit(new CloseScreen());

        @Override
        public Type<CloseScreen> type() { return TYPE; }
    }

    /**
     * S2C: live progress of the wait_for the session is parked in ("Zombies slain — 3 / 5"), sent when the
     * wait arms and whenever the count changes. The client draws it on the current dialog; any new line or
     * close replaces the whole presentation, so no clear packet is needed.
     */
    public record WaitProgress(int sessionId, Component label, int current, int target) implements CustomPacketPayload {
        public static final Type<WaitProgress> TYPE = new Type<>(NpcsLd.id("wait_progress"));
        public static final StreamCodec<RegistryFriendlyByteBuf, WaitProgress> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, WaitProgress::sessionId,
                ComponentSerialization.STREAM_CODEC, WaitProgress::label,
                ByteBufCodecs.VAR_INT, WaitProgress::current,
                ByteBufCodecs.VAR_INT, WaitProgress::target,
                WaitProgress::new);

        @Override
        public Type<WaitProgress> type() { return TYPE; }
    }

    /**
     * S2C: a wait_for parked on a client-reported condition — watch for it and answer with
     * {@link WatchSatisfied}. {@code conditionJson} is the condition through {@code Condition.CODEC};
     * {@code watchId} makes a stale answer (from a wait the server already left) ignorable.
     */
    public record WatchCondition(int sessionId, int watchId, String conditionJson) implements CustomPacketPayload {
        public static final Type<WatchCondition> TYPE = new Type<>(NpcsLd.id("watch_condition"));
        public static final StreamCodec<RegistryFriendlyByteBuf, WatchCondition> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, WatchCondition::sessionId,
                ByteBufCodecs.VAR_INT, WatchCondition::watchId,
                ByteBufCodecs.STRING_UTF8, WatchCondition::conditionJson,
                WatchCondition::new);

        @Override
        public Type<WatchCondition> type() { return TYPE; }
    }

    /** C2S: the watched client-side condition passed. */
    public record WatchSatisfied(int sessionId, int watchId) implements CustomPacketPayload {
        public static final Type<WatchSatisfied> TYPE = new Type<>(NpcsLd.id("watch_satisfied"));
        public static final StreamCodec<RegistryFriendlyByteBuf, WatchSatisfied> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, WatchSatisfied::sessionId,
                ByteBufCodecs.VAR_INT, WatchSatisfied::watchId,
                WatchSatisfied::new);

        @Override
        public Type<WatchSatisfied> type() { return TYPE; }
    }
}
