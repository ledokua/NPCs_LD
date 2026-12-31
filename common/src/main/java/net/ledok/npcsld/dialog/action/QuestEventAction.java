package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.quest.QuestEngine;

/** Tells the player's quests that something happened: every {@code event} objective waiting for it moves by {@code amount}. */
public record QuestEventAction(String event, int amount) implements Action {
    public static final MapCodec<QuestEventAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("event").forGetter(QuestEventAction::event),
            Codec.INT.optionalFieldOf("amount", 1).forGetter(QuestEventAction::amount)
    ).apply(i, QuestEventAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.QUEST_EVENT; }

    @Override
    public void execute(DialogContext ctx) { QuestEngine.event(ctx.player(), event, amount); }
}
