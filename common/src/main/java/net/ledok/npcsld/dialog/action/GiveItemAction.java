package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.function.ObjIntConsumer;

/**
 * Gives the player {@code count} of an item (dropped at their feet if the inventory is full). {@code data}
 * components are applied to every given stack — an item picked from the inventory in the editor carries its
 * components here automatically. {@code powerLevel} scales the stack through {@link #POWER_SCALER} when an
 * item-scaling mod's compat has installed one (Dungeon Difficulty); without one it is ignored.
 */
public record GiveItemAction(Holder<Item> item, int count, Optional<DataComponentPatch> data, int powerLevel)
        implements Action {
    /** Set by compat (Dungeon Difficulty) to scale a stack to a power level; null when no such mod. */
    public static @Nullable ObjIntConsumer<ItemStack> POWER_SCALER;

    public static final MapCodec<GiveItemAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            BuiltInRegistries.ITEM.holderByNameCodec().fieldOf("item").forGetter(GiveItemAction::item),
            Codec.intRange(1, 6400).optionalFieldOf("count", 1).forGetter(GiveItemAction::count),
            DataComponentPatch.CODEC.optionalFieldOf("data").forGetter(GiveItemAction::data),
            Codec.intRange(0, 10000).optionalFieldOf("power_level", 0).forGetter(GiveItemAction::powerLevel)
    ).apply(i, GiveItemAction::new));

    public GiveItemAction(Holder<Item> item, int count) {
        this(item, count, Optional.empty(), 0);
    }

    public GiveItemAction(Holder<Item> item, int count, Optional<DataComponentPatch> data) {
        this(item, count, data, 0);
    }

    @Override
    public ActionType<?> type() { return ActionTypes.GIVE_ITEM; }

    @Override
    public void describeReward(java.util.List<ItemStack> items, java.util.List<net.minecraft.network.chat.Component> notes) {
        ItemStack stack = new ItemStack(item, Math.min(count, 999));
        data.ifPresent(stack::applyComponents);
        if (powerLevel > 0 && POWER_SCALER != null) POWER_SCALER.accept(stack, powerLevel);
        items.add(stack);
    }

    @Override
    public void execute(DialogContext ctx) {
        int remaining = count;
        int max = item.value().getDefaultMaxStackSize();
        while (remaining > 0) {
            int n = Math.min(max, remaining);
            ItemStack stack = new ItemStack(item, n);
            data.ifPresent(stack::applyComponents);
            if (powerLevel > 0 && POWER_SCALER != null) POWER_SCALER.accept(stack, powerLevel);
            if (!ctx.player().getInventory().add(stack)) ctx.player().drop(stack, false);
            remaining -= n;
        }
    }
}
