package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.resources.ResourceLocation;

/** Switches the conversation to another dialog graph (by datapack id). */
public record OpenDialogAction(ResourceLocation dialog) implements Action {
    public static final MapCodec<OpenDialogAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.fieldOf("dialog").forGetter(OpenDialogAction::dialog)
    ).apply(i, OpenDialogAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.OPEN_DIALOG; }

    @Override
    public void execute(DialogContext ctx) { ctx.openDialog(dialog); }
}
