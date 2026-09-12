package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.AbstractContainerMenu;

import java.util.Optional;

/**
 * True while the player has a container menu open — any at all, or the one whose {@link
 * net.minecraft.world.inventory.MenuType} id is {@code menu} (e.g. {@code minecraft:crafting} for the
 * crafting table). Made for {@code wait_for} tutorial steps like "now open a crafting table".
 * <p>
 * Server-side truth only: the player's own inventory screen never opens a menu on the server, so it can
 * never match here (that needs the client-reported conditions planned for the key/screen watch channel).
 */
public record MenuOpenCondition(Optional<ResourceLocation> menu) implements Condition {
    public static final MapCodec<MenuOpenCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.optionalFieldOf("menu").forGetter(MenuOpenCondition::menu)
    ).apply(i, MenuOpenCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.MENU_OPEN; }

    @Override
    public boolean test(DialogContext ctx) {
        AbstractContainerMenu open = ctx.player().containerMenu;
        if (open == null || open == ctx.player().inventoryMenu) return false;
        if (menu.isEmpty()) return true;
        try {
            return menu.get().equals(BuiltInRegistries.MENU.getKey(open.getType()));
        } catch (UnsupportedOperationException e) {
            return false; // a menu without a MenuType (inventory-style) has no id to match
        }
    }
}
