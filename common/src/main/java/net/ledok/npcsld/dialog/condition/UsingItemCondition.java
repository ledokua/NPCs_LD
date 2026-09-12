package net.ledok.npcsld.dialog.condition;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/**
 * True while the player is actively using an item (holding right-click) — drawing a bow, blocking with a
 * shield, eating. {@code item} narrows it to one item or {@code #tag}; {@code minTicks} is how long the
 * use must already have been held, so "draw a bow for a full second" is {@code minTicks} 20 behind a
 * {@code wait_for}.
 */
public record UsingItemCondition(Optional<Either<TagKey<Item>, Holder<Item>>> item, int minTicks) implements Condition {
    public static final MapCodec<UsingItemCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ItemCondition.ITEM_OR_TAG.optionalFieldOf("item").forGetter(UsingItemCondition::item),
            Codec.intRange(1, 20 * 60 * 60).optionalFieldOf("min_ticks", 1).forGetter(UsingItemCondition::minTicks)
    ).apply(i, UsingItemCondition::new));

    /** The item/tag as the string form the codec uses, or "" for any item. */
    public String itemString() {
        return item.map(e -> e.map(t -> "#" + t.location(), h -> BuiltInRegistries.ITEM.getKey(h.value()).toString())).orElse("");
    }

    @Override
    public ConditionType<?> type() { return ConditionTypes.USING_ITEM; }

    @Override
    public boolean test(DialogContext ctx) {
        var player = ctx.player();
        if (!player.isUsingItem() || player.getTicksUsingItem() < minTicks) return false;
        if (item.isEmpty()) return true;
        ItemStack using = player.getUseItem();
        return item.get().map(using::is, h -> using.is(h.value()));
    }
}
