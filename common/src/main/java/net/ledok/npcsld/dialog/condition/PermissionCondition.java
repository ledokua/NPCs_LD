package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;

/** True when the player has at least this operator permission level (0–4). */
public record PermissionCondition(int level) implements Condition {
    public static final MapCodec<PermissionCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.intRange(0, 4).fieldOf("level").forGetter(PermissionCondition::level)
    ).apply(i, PermissionCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.PERMISSION; }

    @Override
    public boolean test(DialogContext ctx) {
        return ctx.player().hasPermissions(level);
    }
}
