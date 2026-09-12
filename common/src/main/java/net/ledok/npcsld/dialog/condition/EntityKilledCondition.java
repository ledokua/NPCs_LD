package net.ledok.npcsld.dialog.condition;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.stats.Stats;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;

/**
 * The player killed {@code amount} of an entity type — one id or a {@code #tag}
 * ({@code #minecraft:skeletons}), summed over the tag. Read from the vanilla "killed" statistic: in a
 * wait_for it counts kills from the moment the wait starts; in a Condition node it is the lifetime total.
 */
public record EntityKilledCondition(Either<TagKey<EntityType<?>>, Holder<EntityType<?>>> entity, int amount)
        implements Condition, CountingCondition {
    /** "minecraft:zombie" or "#minecraft:skeletons". */
    public static final Codec<Either<TagKey<EntityType<?>>, Holder<EntityType<?>>>> ENTITY_OR_TAG = Codec.STRING.comapFlatMap(
            EntityKilledCondition::parseOrError,
            e -> e.map(t -> "#" + t.location(), h -> BuiltInRegistries.ENTITY_TYPE.getKey(h.value()).toString()));

    public static final MapCodec<EntityKilledCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ENTITY_OR_TAG.fieldOf("entity").forGetter(EntityKilledCondition::entity),
            Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(EntityKilledCondition::amount)
    ).apply(i, EntityKilledCondition::new));

    public String entityString() {
        return entity.map(t -> "#" + t.location(), h -> BuiltInRegistries.ENTITY_TYPE.getKey(h.value()).toString());
    }

    public static DataResult<Either<TagKey<EntityType<?>>, Holder<EntityType<?>>>> parseOrError(String s) {
        if (s.startsWith("#")) {
            ResourceLocation rl = ResourceLocation.tryParse(s.substring(1));
            return rl == null ? DataResult.error(() -> "Invalid tag id " + s)
                    : DataResult.success(Either.left(TagKey.create(Registries.ENTITY_TYPE, rl)));
        }
        ResourceLocation rl = ResourceLocation.tryParse(s);
        if (rl == null) return DataResult.error(() -> "Invalid entity id " + s);
        return BuiltInRegistries.ENTITY_TYPE.getOptional(rl)
                .map(t -> DataResult.success(Either.<TagKey<EntityType<?>>, Holder<EntityType<?>>>right(BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(t))))
                .orElseGet(() -> DataResult.error(() -> "Unknown entity type " + s));
    }

    @Override
    public ConditionType<?> type() { return ConditionTypes.ENTITY_KILLED; }

    @Override
    public long count(DialogContext ctx) {
        var stats = ctx.player().getStats();
        return entity.map(
                tag -> {
                    long sum = 0;
                    for (Holder<EntityType<?>> h : BuiltInRegistries.ENTITY_TYPE.getTagOrEmpty(tag)) {
                        sum += stats.getValue(Stats.ENTITY_KILLED.get(h.value()));
                    }
                    return sum;
                },
                h -> (long) stats.getValue(Stats.ENTITY_KILLED.get(h.value())));
    }

    @Override
    public boolean test(DialogContext ctx) { return count(ctx) >= amount; }
}
