package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.runtime.DialogSession;
import net.ledok.npcsld.dialog.runtime.DialogSessions;

/**
 * Client-reported: a named part of a VectorLib screen is on the player's screen right now — a mod's node id such as
 * {@code eden_ld:hub/page/mail}, which shows once the player has opened their mail. Checks the result rather than a
 * click, so it passes however the player got there. Pairs with a dialog line's {@code highlight}.
 * <p>
 * Only works inside a wait_for (see {@link ClientCondition}).
 */
public record PartShownCondition(String part) implements Condition, ClientCondition {
    public static final MapCodec<PartShownCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.validate(s -> s.isBlank() ? DataResult.error(() -> "part_shown needs a part id") : DataResult.success(s))
                    .fieldOf("part").forGetter(PartShownCondition::part)
    ).apply(i, PartShownCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.PART_SHOWN; }

    @Override
    public boolean test(DialogContext ctx) {
        DialogSession session = DialogSessions.get(ctx.player());
        return session != null && session.clientWatchSatisfied();
    }
}
