package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;

import java.util.Optional;

/**
 * The player's value of any registered attribute within {@code [min, max]} — vanilla ones like
 * {@code minecraft:generic.max_health}, and anything other mods register (Spell Power's schools, for one).
 * An attribute the player does not have reads as 0.
 */
public record AttributeCondition(ResourceLocation attribute, double min, double max) implements Condition {
    public static final MapCodec<AttributeCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.fieldOf("attribute").forGetter(AttributeCondition::attribute),
            Codec.DOUBLE.optionalFieldOf("min", -Double.MAX_VALUE).forGetter(AttributeCondition::min),
            Codec.DOUBLE.optionalFieldOf("max", Double.MAX_VALUE).forGetter(AttributeCondition::max)
    ).apply(i, AttributeCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.ATTRIBUTE; }

    @Override
    public boolean test(DialogContext ctx) {
        Optional<Holder.Reference<Attribute>> holder = BuiltInRegistries.ATTRIBUTE.getHolder(attribute);
        if (holder.isEmpty()) return false;
        var instance = ctx.player().getAttributes().getInstance(holder.get());
        double value = instance != null ? instance.getValue() : 0;
        return value >= min && value <= max;
    }
}
