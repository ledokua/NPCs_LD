package net.ledok.npcsld.dialog.condition;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mojang.serialization.Codec;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.core.Holder;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;

/**
 * True when the item (or any item of a {@code #tag}) sits in the given equipment slot — armor
 * ("wearing the guild helmet") or mainhand / offhand ("holding a fishing rod").
 */
public record EquipmentCondition(EquipmentSlot slot, Either<TagKey<Item>, Holder<Item>> item) implements Condition {
    public static final Codec<EquipmentSlot> SLOT_CODEC = net.ledok.npcsld.util.Codecs.EQUIPMENT_SLOT;

    public static final MapCodec<EquipmentCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            SLOT_CODEC.optionalFieldOf("slot", EquipmentSlot.MAINHAND).forGetter(EquipmentCondition::slot),
            ItemCondition.ITEM_OR_TAG.fieldOf("item").forGetter(EquipmentCondition::item)
    ).apply(i, EquipmentCondition::new));

    /** The item/tag as the string form the codec uses. */
    public String itemString() {
        return item.map(t -> "#" + t.location(), h -> net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(h.value()).toString());
    }

    @Override
    public ConditionType<?> type() { return ConditionTypes.EQUIPMENT; }

    @Override
    public boolean test(DialogContext ctx) {
        return ItemCondition.stackMatches(ctx.player().getItemBySlot(slot), item, null);
    }
}
