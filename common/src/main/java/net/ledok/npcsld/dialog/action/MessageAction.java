package net.ledok.npcsld.dialog.action;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.npcsld.util.ItemPlaceholders;
import net.ledok.npcsld.util.Placeholders;
import net.minecraft.network.chat.Component;


/**
 * Shows a message to the triggering player: in chat, on the action bar, or as a title. Sent as an
 * {@link DialogPayloads.NpcMessage}, so the client resolves {@code {t:}} keys the server doesn't know in its own
 * language (resource packs included) and drops sizes, which vanilla's renderers can't draw, before showing it.
 */
public record MessageAction(Component text, Display display) implements Action {
    public enum Display {
        CHAT, ACTIONBAR, TITLE;
        public static final Codec<Display> CODEC = Codecs.lowercaseEnum(Display.class);
    }

    public static final MapCodec<MessageAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codecs.TEXT.fieldOf("text").forGetter(MessageAction::text),
            Display.CODEC.optionalFieldOf("display", Display.CHAT).forGetter(MessageAction::display)
    ).apply(i, MessageAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.MESSAGE; }

    @Override
    public void execute(DialogContext ctx) {
        // Vanilla's chat/title renderers cannot draw icons: {item:} becomes a hoverable item name here.
        Component resolved = ItemPlaceholders.toChat(Placeholders.apply(text, ctx.player(), ctx.npc()));
        DialogNetwork.INSTANCE.sendToPlayer(ctx.player(), new DialogPayloads.NpcMessage(resolved, display));
    }
}
