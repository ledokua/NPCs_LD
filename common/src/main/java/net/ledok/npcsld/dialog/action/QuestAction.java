package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.quest.QuestEngine;
import net.ledok.npcsld.util.Codecs;

/**
 * Does something to another quest in passing: a reward that opens the next one, a word that ruins somebody's plans. The
 * quest itself is made of quest nodes; this only names it.
 */
public record QuestAction(String quest, Op op) implements Action {
    public enum Op {
        /** Take it, if it can be taken. */
        TAKE,
        /** Fail it, if it is under way. */
        FAIL,
        /** As if the player had never heard of it. */
        FORGET;
        public static final Codec<Op> CODEC = Codecs.lowercaseEnum(Op.class);
    }

    public static final MapCodec<QuestAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("quest").forGetter(QuestAction::quest),
            Op.CODEC.optionalFieldOf("op", Op.TAKE).forGetter(QuestAction::op)
    ).apply(i, QuestAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.QUEST; }

    @Override
    public void execute(DialogContext ctx) {
        switch (op) {
            case TAKE -> QuestEngine.take(ctx.player(), quest, ctx.npc() == null ? null : ctx.npc().getUUID());
            case FAIL -> QuestEngine.fail(ctx.player(), quest);
            case FORGET -> QuestEngine.forget(ctx.player(), quest);
        }
    }
}
