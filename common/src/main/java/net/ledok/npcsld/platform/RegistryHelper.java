package net.ledok.npcsld.platform;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ItemLike;

import java.util.ServiceLoader;
import java.util.function.Supplier;

/**
 * Registration differs per loader: Fabric registers on the spot, NeoForge only inside its registry events —
 * and it also refuses to even <em>construct</em> an {@link EntityType} or {@link Item} outside them (their
 * constructors claim an intrusive registry holder). So everything is handed over as a supplier and the loader
 * decides when to call it; the objects themselves are created lazily by their owners.
 */
public interface RegistryHelper {
    RegistryHelper INSTANCE = ServiceLoader.load(RegistryHelper.class).findFirst()
            .orElseThrow(() -> new IllegalStateException("No RegistryHelper service"));

    <T extends Entity> void registerEntityType(ResourceLocation id, Supplier<EntityType<T>> type);

    void registerItem(ResourceLocation id, Supplier<? extends Item> item);

    void registerAttributes(Supplier<? extends EntityType<? extends LivingEntity>> type, Supplier<AttributeSupplier.Builder> attributes);

    void addToCreativeTab(ResourceKey<CreativeModeTab> tab, Supplier<? extends ItemLike> item);

    static ResourceKey<CreativeModeTab> tab(ResourceLocation id) {
        return ResourceKey.create(Registries.CREATIVE_MODE_TAB, id);
    }
}
