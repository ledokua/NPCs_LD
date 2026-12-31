package net.ledok.npcsld.dialog.condition;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.quest.QuestCounter;
import net.ledok.npcsld.quest.QuestPlaces;
import net.ledok.npcsld.quest.QuestTarget;
import net.ledok.npcsld.util.Codecs;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/**
 * Quest objective: kill {@code amount} of something in a certain way. Unlike {@code entity_killed}, which reads the
 * statistics, this one sees each kill as it happens.
 *
 * @param entity   what; left out, anything alive
 * @param weapon   the item (or {@code #tag}) it must be killed with
 * @param at       where the player must stand
 * @param distance the least distance between the two, in blocks
 * @param time     the time of day it must be
 * @param oneLife  dying starts the count anew
 */
public record KillCondition(Optional<Either<TagKey<EntityType<?>>, Holder<EntityType<?>>>> entity, int amount,
                            Optional<Either<TagKey<Item>, Holder<Item>>> weapon, Optional<QuestTarget> at, double distance,
                            Time time, boolean oneLife) implements QuestCounter {
    public enum Time {
        ANY, DAY, NIGHT;
        public static final Codec<Time> CODEC = Codecs.lowercaseEnum(Time.class);
    }

    public static final MapCodec<KillCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            EntityKilledCondition.ENTITY_OR_TAG.optionalFieldOf("entity").forGetter(KillCondition::entity),
            Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(KillCondition::amount),
            ItemCondition.ITEM_OR_TAG.optionalFieldOf("weapon").forGetter(KillCondition::weapon),
            QuestTarget.CODEC.optionalFieldOf("at").forGetter(KillCondition::at),
            Codec.doubleRange(0, 512).optionalFieldOf("distance", 0.0).forGetter(KillCondition::distance),
            Time.CODEC.optionalFieldOf("time", Time.ANY).forGetter(KillCondition::time),
            Codec.BOOL.optionalFieldOf("one_life", false).forGetter(KillCondition::oneLife)
    ).apply(i, KillCondition::new));

    public String entityString() {
        return entity.map(e -> e.map(t -> "#" + t.location(), h -> BuiltInRegistries.ENTITY_TYPE.getKey(h.value()).toString())).orElse("");
    }

    public String weaponString() {
        return weapon.map(w -> w.map(t -> "#" + t.location(), h -> BuiltInRegistries.ITEM.getKey(h.value()).toString())).orElse("");
    }

    @Override public ConditionType<?> type() { return ConditionTypes.KILL; }
    @Override public long goal() { return amount; }
    @Override public long died(long count) { return oneLife ? 0 : count; }

    @Override
    public long killed(ServerPlayer player, LivingEntity victim, DamageSource source, long count) {
        if (entity.isPresent() && !entity.get().map(t -> victim.getType().is(t), h -> victim.getType() == h.value())) return count;
        if (weapon.isPresent()) {
            ItemStack with = source.getWeaponItem();
            if (with == null) with = player.getMainHandItem();
            if (!ItemCondition.stackMatches(with, weapon.get(), null)) return count;
        }
        if (at.isPresent() && !QuestPlaces.near(player, at.get())) return count;
        if (distance > 0 && player.distanceToSqr(victim) < distance * distance) return count;
        // The same halves the day is told in by the time condition: 13000 is when beds open up.
        long hour = player.level().getDayTime() % 24000;
        boolean night = hour >= 13000 && hour < 23000;
        if (time == Time.DAY && night || time == Time.NIGHT && !night) return count;
        return count + 1;
    }
}
