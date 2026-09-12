package net.ledok.npcsld.dialog.condition;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/**
 * True when the player's inventory holds at least {@code count} of the item — or of any item in a tag when
 * the id is written {@code #namespace:path}. With {@code matchData} set, a stack only counts when its data
 * components equal {@code data} — e.g. a carrot carrying a {@code custom_data} quest tag (an empty
 * {@code data} then means "no extra data").
 */
public record ItemCondition(Either<TagKey<Item>, Holder<Item>> item, int count, boolean matchData,
                            Optional<DataComponentPatch> data) implements Condition {
    /** "minecraft:emerald" or "#minecraft:planks" — plain strings, so no registry ops are needed. */
    public static final Codec<Either<TagKey<Item>, Holder<Item>>> ITEM_OR_TAG = Codec.STRING.comapFlatMap(
            ItemCondition::parseItemOrError,
            e -> e.map(t -> "#" + t.location(), h -> BuiltInRegistries.ITEM.getKey(h.value()).toString()));

    public static final MapCodec<ItemCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ITEM_OR_TAG.fieldOf("item").forGetter(ItemCondition::item),
            Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("count", 1).forGetter(ItemCondition::count),
            Codec.BOOL.optionalFieldOf("match_data", false).forGetter(ItemCondition::matchData),
            DataComponentPatch.CODEC.optionalFieldOf("data").forGetter(ItemCondition::data)
    ).apply(i, ItemCondition::new));

    public ItemCondition(Holder<Item> item, int count) {
        this(Either.right(item), count, false, Optional.empty());
    }

    public ItemCondition(Holder<Item> item, int count, boolean matchData, Optional<DataComponentPatch> data) {
        this(Either.right(item), count, matchData, data);
    }

    /** The item/tag as the string form the codec uses. */
    public String itemString() {
        return item.map(t -> "#" + t.location(), h -> BuiltInRegistries.ITEM.getKey(h.value()).toString());
    }

    public static Optional<Either<TagKey<Item>, Holder<Item>>> parseItem(String s) {
        return parseItemOrError(s).result();
    }

    private static DataResult<Either<TagKey<Item>, Holder<Item>>> parseItemOrError(String s) {
        if (s.startsWith("#")) {
            ResourceLocation rl = ResourceLocation.tryParse(s.substring(1));
            return rl == null ? DataResult.error(() -> "Invalid tag id " + s)
                    : DataResult.success(Either.left(TagKey.create(Registries.ITEM, rl)));
        }
        ResourceLocation rl = ResourceLocation.tryParse(s);
        if (rl == null) return DataResult.error(() -> "Invalid item id " + s);
        return BuiltInRegistries.ITEM.getOptional(rl)
                .map(item -> DataResult.success(Either.<TagKey<Item>, Holder<Item>>right(BuiltInRegistries.ITEM.wrapAsHolder(item))))
                .orElseGet(() -> DataResult.error(() -> "Unknown item " + s));
    }

    @Override
    public ConditionType<?> type() { return ConditionTypes.ITEM; }

    @Override
    public boolean test(DialogContext ctx) {
        DataComponentPatch want = matchData ? data.orElse(DataComponentPatch.EMPTY) : null;
        int total = 0;
        var inv = ctx.player().getInventory();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (!stackMatches(stack, item, want)) continue;
            total += stack.getCount();
            if (total >= count) return true;
        }
        return false;
    }

    /** Shared matcher (used by the take-item action too): item/tag plus, when non-null, exact component data. */
    public static boolean stackMatches(ItemStack stack, Either<TagKey<Item>, Holder<Item>> item,
                                       @org.jetbrains.annotations.Nullable DataComponentPatch want) {
        if (stack.isEmpty()) return false;
        if (!item.map(stack::is, stack::is)) return false;
        return want == null || stack.getComponentsPatch().equals(want);
    }
}
