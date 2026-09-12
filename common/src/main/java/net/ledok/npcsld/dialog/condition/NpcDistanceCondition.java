package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.runtime.DialogSession;
import net.ledok.npcsld.dialog.runtime.DialogSessions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * True while the player's distance to the NPC is in the {@code min}..{@code max} band (blocks; either end
 * open) — "within 8", "beyond 10", or both. Falls back to where the conversation started when the NPC is
 * gone or the dialog was opened by command; a different dimension never matches. The custom-handling
 * sibling of a wait_for's abandon radius: branch on it to say "hey, come back!" instead of silently closing.
 */
public record NpcDistanceCondition(double min, double max) implements Condition {
    public static final MapCodec<NpcDistanceCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.doubleRange(0, 1024).optionalFieldOf("min", 0.0).forGetter(NpcDistanceCondition::min),
            Codec.doubleRange(0, Double.MAX_VALUE).optionalFieldOf("max", Double.MAX_VALUE).forGetter(NpcDistanceCondition::max)
    ).apply(i, NpcDistanceCondition::new));

    /** "Within {@code max} blocks". */
    public static NpcDistanceCondition within(double max) { return new NpcDistanceCondition(0, max); }

    @Override
    public ConditionType<?> type() { return ConditionTypes.NPC_DISTANCE; }

    @Override
    public boolean test(DialogContext ctx) {
        var player = ctx.player();
        Entity npc = ctx.npc();
        Vec3 at;
        if (npc != null && !npc.isRemoved()) {
            if (npc.level().dimension() != player.level().dimension()) return false;
            at = npc.position();
        } else {
            DialogSession session = DialogSessions.get(player);
            if (session == null || session.anchorDim() != player.level().dimension()) return false;
            at = session.anchorPos();
        }
        double dist = player.position().distanceTo(at);
        return dist >= min && dist <= max;
    }
}
