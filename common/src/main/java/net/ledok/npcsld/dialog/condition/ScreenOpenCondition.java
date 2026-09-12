package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.runtime.DialogSession;
import net.ledok.npcsld.dialog.runtime.DialogSessions;

/**
 * Client-reported: a screen is open on the player's client — any at all ({@code screen} empty), a
 * registered alias ({@code inventory}, and compat mods add theirs: {@code ftbquests:book},
 * {@code puffish_skills:screen}), or a screen class name. Complements the server-side menu_open
 * condition, which cannot see menu-less screens like the player's own inventory or a quest book.
 * <p>
 * Only works inside a wait_for (see {@link ClientCondition}).
 */
public record ScreenOpenCondition(String screen) implements Condition, ClientCondition {
    public static final MapCodec<ScreenOpenCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.optionalFieldOf("screen", "").forGetter(ScreenOpenCondition::screen)
    ).apply(i, ScreenOpenCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.SCREEN_OPEN; }

    @Override
    public boolean test(DialogContext ctx) {
        DialogSession session = DialogSessions.get(ctx.player());
        return session != null && session.clientWatchSatisfied();
    }
}
