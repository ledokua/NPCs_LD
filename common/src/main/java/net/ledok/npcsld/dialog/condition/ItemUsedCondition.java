package net.ledok.npcsld.dialog.condition;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.stats.Stats;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

/**
 * The player successfully used an item {@code amount} times — one item id or a {@code #tag}, summed
 * over the tag. Read from the vanilla "items used" statistic, which items award only when the use
 * actually happened: a thrown eye of ender / ender pearl / snowball, a shot (not just drawn) bow, food
 * eaten to the end, a splash potion that left the hand. That makes this the condition for instant-use
 * items, which never enter the held-right-click state {@code using_item} watches. Poll-friendly like
 * {@code block_broken}: in a wait_for it counts uses from the moment the wait starts; in a Condition
 * node it is the lifetime total.
 */
public record ItemUsedCondition(Either<TagKey<Item>, Holder<Item>> item, int amount)
        implements Condition, CountingCondition {
    public static final MapCodec<ItemUsedCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ItemCondition.ITEM_OR_TAG.fieldOf("item").forGetter(ItemUsedCondition::item),
            Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(ItemUsedCondition::amount)
    ).apply(i, ItemUsedCondition::new));

    /** "minecraft:ender_eye" or "#namespace:tag". */
    public String itemString() {
        return item.map(t -> "#" + t.location(), h -> BuiltInRegistries.ITEM.getKey(h.value()).toString());
    }

    @Override
    public ConditionType<?> type() { return ConditionTypes.ITEM_USED; }

    @Override
    public long count(DialogContext ctx) {
        var stats = ctx.player().getStats();
        return item.map(
                tag -> {
                    long sum = 0;
                    for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(tag)) {
                        sum += stats.getValue(Stats.ITEM_USED.get(h.value()));
                    }
                    return sum;
                },
                h -> (long) stats.getValue(Stats.ITEM_USED.get(h.value())));
    }

    @Override
    public boolean test(DialogContext ctx) { return count(ctx) >= amount; }
}
