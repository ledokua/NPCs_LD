package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.MapCodec;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.runtime.DialogSession;
import net.ledok.npcsld.dialog.runtime.DialogSessions;

/**
 * True once the player has right-clicked the conversation's NPC again while it was parked in a wait.
 * The "come back and talk to me" step of a free-walk quest: put it behind a {@code wait_for}; the
 * re-click is consumed by whichever walk runs next, so it cannot satisfy two waits.
 */
public record TalkedAgainCondition() implements Condition, WaitOnlyCondition {
    public static final MapCodec<TalkedAgainCondition> CODEC = MapCodec.unit(TalkedAgainCondition::new);

    @Override
    public ConditionType<?> type() { return ConditionTypes.TALKED_AGAIN; }

    @Override
    public boolean test(DialogContext ctx) {
        DialogSession session = DialogSessions.get(ctx.player());
        return session != null && session.interactPending();
    }
}
