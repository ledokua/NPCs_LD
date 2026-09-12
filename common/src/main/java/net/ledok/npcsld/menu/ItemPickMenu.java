package net.ledok.npcsld.menu;

import net.ledok.npcsld.NpcsLd;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

/**
 * Slot-less menu backing the client-side item pick screen. Recipe-viewer mods (EMI) only attach their
 * panels to container screens, so the picker must be one; the server never opens this menu. The
 * {@link MenuType} constructor is loader-access-widened, so loader glue constructs it and registers here.
 */
public class ItemPickMenu extends AbstractContainerMenu {
    public static MenuType<ItemPickMenu> TYPE;

    /** Called once from loader glue with a freshly constructed type. */
    public static void register(MenuType<ItemPickMenu> type) {
        TYPE = Registry.register(BuiltInRegistries.MENU, NpcsLd.id("item_pick"), type);
    }

    public ItemPickMenu(int containerId, Inventory inventory) {
        super(TYPE, containerId);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }
}
