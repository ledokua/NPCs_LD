package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;

/** True when the player has completed the advancement. */
public record AdvancementCondition(ResourceLocation advancement) implements Condition {
    public static final MapCodec<AdvancementCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.fieldOf("advancement").forGetter(AdvancementCondition::advancement)
    ).apply(i, AdvancementCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.ADVANCEMENT; }

    @Override
    public boolean test(DialogContext ctx) {
        AdvancementHolder holder = ctx.player().server.getAdvancements().get(advancement);
        return holder != null && ctx.player().getAdvancements().getOrStartProgress(holder).isDone();
    }
}
