package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.MapCodec;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.DialogPayloads;
import net.minecraft.server.level.ServerPlayer;

/**
 * Closes whatever screen the player has open client-side — the quest book an earlier action opened, the
 * skills screen, a crafting table — the polite way (the screen's own onClose), and never the dialog's own
 * screen. A screen with no server-side handle (FTB's book, Puffish's skills) can only be closed this way.
 */
public record CloseScreenAction() implements Action {
    public static final MapCodec<CloseScreenAction> CODEC = MapCodec.unit(new CloseScreenAction());

    @Override
    public ActionType<?> type() { return ActionTypes.CLOSE_SCREEN; }

    @Override
    public void execute(DialogContext ctx) {
        ServerPlayer player = ctx.player();
        // Container screens also have server state; drop it so the client and server agree.
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        DialogNetwork.INSTANCE.sendToPlayer(player, new DialogPayloads.CloseScreen());
    }
}
