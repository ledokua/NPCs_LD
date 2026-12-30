package net.ledok.npcsld.quest;

import net.ledok.npcsld.dialog.condition.ItemCondition;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Counting and taking the items an {@link ItemCondition} describes. */
public final class QuestItems {
    private QuestItems() {}

    private static DataComponentPatch data(ItemCondition c) {
        return c.matchData() ? c.data().orElse(DataComponentPatch.EMPTY) : null;
    }

    public static int count(ServerPlayer player, ItemCondition c) {
        int n = 0;
        var inv = player.getInventory();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (ItemCondition.stackMatches(stack, c.item(), data(c))) n += stack.getCount();
        }
        return n;
    }

    /** Takes up to {@code max}; returns how many it was. */
    public static int take(ServerPlayer player, ItemCondition c, int max) {
        int left = max;
        var inv = player.getInventory();
        for (int slot = 0; slot < inv.getContainerSize() && left > 0; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (!ItemCondition.stackMatches(stack, c.item(), data(c))) continue;
            int n = Math.min(left, stack.getCount());
            stack.shrink(n);
            left -= n;
        }
        if (left < max) {
            player.containerMenu.broadcastChanges();
            player.inventoryMenu.slotsChanged(inv);
        }
        return max - left;
    }
}
