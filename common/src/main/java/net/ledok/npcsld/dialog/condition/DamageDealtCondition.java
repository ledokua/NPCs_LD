package net.ledok.npcsld.dialog.condition;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.runtime.DamageTally;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.tags.TagKey;

import java.util.Optional;

/**
 * The player dealt {@code hp} damage — to anything, or to one entity type / {@code #tag}
 * ({@code minecraft:player} covers PvP). Counted from the loader's damage event as damage actually
 * taken (after armor), so it is wait_for-only: the tally has no meaningful lifetime total.
 */
public record DamageDealtCondition(Optional<Either<TagKey<EntityType<?>>, Holder<EntityType<?>>>> entity, int hp)
        implements Condition, CountingCondition, WaitOnlyCondition {

    public static final MapCodec<DamageDealtCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            EntityKilledCondition.ENTITY_OR_TAG.optionalFieldOf("entity").forGetter(DamageDealtCondition::entity),
            Codec.intRange(1, 100_000_000).fieldOf("hp").forGetter(DamageDealtCondition::hp)
    ).apply(i, DamageDealtCondition::new));

    /** "" for anything, else the id / #tag string the editor shows. */
    public String entityString() {
        return entity.map(e -> e.map(t -> "#" + t.location(),
                h -> BuiltInRegistries.ENTITY_TYPE.getKey(h.value()).toString())).orElse("");
    }

    @Override
    public ConditionType<?> type() { return ConditionTypes.DAMAGE_DEALT; }

    @Override
    public long count(DialogContext ctx) {
        var player = ctx.player().getUUID();
        if (entity.isEmpty()) return DamageTally.tenths(player, DamageTally.ANY);
        return entity.get().map(
                tag -> {
                    long sum = 0;
                    for (Holder<EntityType<?>> h : BuiltInRegistries.ENTITY_TYPE.getTagOrEmpty(tag)) {
                        sum += DamageTally.tenths(player, BuiltInRegistries.ENTITY_TYPE.getKey(h.value()).toString());
                    }
                    return sum;
                },
                h -> DamageTally.tenths(player, BuiltInRegistries.ENTITY_TYPE.getKey(h.value()).toString()));
    }

    /** The tally is in tenths of a health point; the wait compares count() growth against this. */
    @Override
    public int amount() { return hp * 10; }

    @Override
    public boolean test(DialogContext ctx) { return false; }
}
