package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.resources.ResourceLocation;

/** True when the player is in this dimension (minecraft:overworld / the_nether / the_end / modded). */
public record DimensionCondition(ResourceLocation dimension) implements Condition {
    public static final MapCodec<DimensionCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.fieldOf("dimension").forGetter(DimensionCondition::dimension)
    ).apply(i, DimensionCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.DIMENSION; }

    @Override
    public boolean test(DialogContext ctx) {
        return ctx.player().level().dimension().location().equals(dimension);
    }
}
