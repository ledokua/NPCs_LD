package net.ledok.npcsld.dialog.action;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.util.Placeholders;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;


/** Shows a message to the triggering player: in chat, on the action bar, or as a title. */
public record MessageAction(Component text, Display display) implements Action {
    public enum Display {
        CHAT, ACTIONBAR, TITLE;
        public static final Codec<Display> CODEC = Codecs.lowercaseEnum(Display.class);
    }

    public static final MapCodec<MessageAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ComponentSerialization.CODEC.fieldOf("text").forGetter(MessageAction::text),
            Display.CODEC.optionalFieldOf("display", Display.CHAT).forGetter(MessageAction::display)
    ).apply(i, MessageAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.MESSAGE; }

    @Override
    public void execute(DialogContext ctx) {
        Component resolved = Placeholders.apply(text, ctx.player(), ctx.npc());
        switch (display) {
            case ACTIONBAR -> ctx.player().displayClientMessage(resolved, true);
            case TITLE -> ctx.player().connection.send(new ClientboundSetTitleTextPacket(resolved));
            default -> ctx.player().sendSystemMessage(resolved);
        }
    }
}
