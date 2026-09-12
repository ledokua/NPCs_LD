package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.runtime.DialogSession;
import net.ledok.npcsld.dialog.runtime.DialogSessions;

/**
 * Client-reported: the player pressed (or held) the key bound to a key mapping — {@code key.inventory},
 * {@code key.jump}, another mod's {@code key.zoomify.zoom}. Matched by mapping name, so it follows each
 * player's own remapped keys. {@code heldTicks} of 1 is a press; 20 is "hold it a full second".
 * <p>
 * Only works inside a wait_for (see {@link ClientCondition}); dialog text can show the player's actual
 * binding with the {@code {key:key.inventory}} placeholder.
 */
public record KeyCondition(String key, int heldTicks) implements Condition, ClientCondition {
    public static final MapCodec<KeyCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("key").forGetter(KeyCondition::key),
            Codec.intRange(1, 20 * 60 * 60).optionalFieldOf("held_ticks", 1).forGetter(KeyCondition::heldTicks)
    ).apply(i, KeyCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.KEY; }

    @Override
    public boolean test(DialogContext ctx) {
        DialogSession session = DialogSessions.get(ctx.player());
        return session != null && session.clientWatchSatisfied();
    }
}
