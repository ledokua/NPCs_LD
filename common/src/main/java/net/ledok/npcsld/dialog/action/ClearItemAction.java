package net.ledok.npcsld.dialog.action;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.condition.ItemCondition;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/**
 * Removes up to {@code count} matching items from the player's inventory, like a vanilla {@code /clear} —
 * the quest turn-in counterpart to give item. Matching mirrors the item condition: {@code #tag} ids and
 * data-component matching work the same way, so "has 8 quest carrots" and "clear 8 quest carrots" pair up
 * exactly. {@code to} says where the removed items go: {@code destroy} is the confiscation default,
 * {@code drop} tosses them at the player's feet. Renamed from "take item" — the old
 * {@code npcs_ld:take_item} id still loads, saves write {@code npcs_ld:clear_item}.
 */
public record ClearItemAction(Either<TagKey<Item>, Holder<Item>> item, int count, boolean matchData,
                              Optional<DataComponentPatch> data, Destination to) implements Action {
    public enum Destination {
        DESTROY, DROP;
        public static final Codec<Destination> CODEC = net.ledok.npcsld.util.Codecs.lowercaseEnum(Destination.class);
    }

    public static final MapCodec<ClearItemAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ItemCondition.ITEM_OR_TAG.fieldOf("item").forGetter(ClearItemAction::item),
            Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("count", 1).forGetter(ClearItemAction::count),
            Codec.BOOL.optionalFieldOf("match_data", false).forGetter(ClearItemAction::matchData),
            DataComponentPatch.CODEC.optionalFieldOf("data").forGetter(ClearItemAction::data),
            Destination.CODEC.optionalFieldOf("to", Destination.DESTROY).forGetter(ClearItemAction::to)
    ).apply(i, ClearItemAction::new));

    /** The item/tag as the string form the codec uses. */
    public String itemString() {
        return item.map(t -> "#" + t.location(), h -> net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(h.value()).toString());
    }

    @Override
    public ActionType<?> type() { return ActionTypes.CLEAR_ITEM; }

    @Override
    public void execute(DialogContext ctx) {
        DataComponentPatch want = matchData ? data.orElse(DataComponentPatch.EMPTY) : null;
        int remaining = count;
        var inv = ctx.player().getInventory();
        for (int slot = 0; slot < inv.getContainerSize() && remaining > 0; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (!ItemCondition.stackMatches(stack, item, want)) continue;
            int take = Math.min(remaining, stack.getCount());
            if (to == Destination.DROP) ctx.player().drop(stack.copyWithCount(take), false);
            stack.shrink(take);
            remaining -= take;
        }
        ctx.player().containerMenu.broadcastChanges();
        ctx.player().inventoryMenu.slotsChanged(inv);
    }
}
