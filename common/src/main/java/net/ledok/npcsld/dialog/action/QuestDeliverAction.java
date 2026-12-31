package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.quest.QuestEngine;

/** Takes what the player has of the items a quest's {@code hand_in} objectives still want; the rest can come later. */
public record QuestDeliverAction(String quest) implements Action {
    public static final MapCodec<QuestDeliverAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("quest").forGetter(QuestDeliverAction::quest)
    ).apply(i, QuestDeliverAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.QUEST_DELIVER; }

    @Override
    public void execute(DialogContext ctx) { QuestEngine.deliver(ctx.player(), quest); }
}
