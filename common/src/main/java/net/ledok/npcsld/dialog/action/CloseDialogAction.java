package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.MapCodec;
import net.ledok.npcsld.dialog.DialogContext;

public record CloseDialogAction() implements Action {
    public static final MapCodec<CloseDialogAction> CODEC = MapCodec.unit(new CloseDialogAction());

    @Override
    public ActionType<?> type() { return ActionTypes.CLOSE_DIALOG; }

    @Override
    public void execute(DialogContext ctx) { ctx.closeDialog(); }
}
