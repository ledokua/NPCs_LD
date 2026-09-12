package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.MapCodec;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.runtime.DialogSession;
import net.ledok.npcsld.dialog.runtime.DialogSessions;

/**
 * True once the player has right-clicked the conversation's NPC again — the "come back and talk to me"
 * step of a free-walk quest; put it behind a {@code wait_for}. A click just before the wait arms (the
 * line ahead of it still typing or pacing its auto_continue) counts too: the click stays pending until
 * a wait passes or the next line is shown, so it cannot satisfy two waits.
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
