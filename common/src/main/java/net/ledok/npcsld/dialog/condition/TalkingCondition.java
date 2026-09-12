package net.ledok.npcsld.dialog.condition;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.runtime.DialogSession;
import net.ledok.npcsld.dialog.runtime.DialogSessions;


/**
 * True while the player has a conversation open. Mostly used inverted, on a {@link
 * net.ledok.npcsld.dialog.node.BubbleNode}'s {@code visible} input, so an NPC stops calling out to
 * someone already standing in front of it — no flag to set at the start and lose to a disconnect.
 */
public record TalkingCondition(Scope scope) implements Condition {
    public enum Scope {
        /** Talking to the NPC this condition is evaluated for. */
        THIS_NPC,
        /** Talking to any NPC at all. */
        ANY_NPC;

        public static final Codec<Scope> CODEC = Codecs.lowercaseEnum(Scope.class);
    }

    public static final MapCodec<TalkingCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Scope.CODEC.optionalFieldOf("scope", Scope.THIS_NPC).forGetter(TalkingCondition::scope)
    ).apply(i, TalkingCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.TALKING; }

    @Override
    public boolean test(DialogContext ctx) {
        DialogSession session = DialogSessions.get(ctx.player());
        if (session == null) return false;
        if (scope == Scope.ANY_NPC) return true;
        // By UUID, not identity: the session's entity instance goes stale if the NPC's chunk reloads
        // mid-conversation (free-walk quests make that an everyday case).
        return ctx.npc() != null && session.npc() != null
                && ctx.npc().getUUID().equals(session.npc().getUUID());
    }
}
