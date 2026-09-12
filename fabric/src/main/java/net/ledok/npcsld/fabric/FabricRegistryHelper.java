package net.ledok.npcsld.fabric;

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.ledok.npcsld.platform.RegistryHelper;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ItemLike;

import java.util.function.Supplier;

/** Fabric registers on the spot; the suppliers are simply resolved here. */
public final class FabricRegistryHelper implements RegistryHelper {
    @Override
    public <T extends Entity> void registerEntityType(ResourceLocation id, Supplier<EntityType<T>> type) {
        Registry.register(BuiltInRegistries.ENTITY_TYPE, id, type.get());
    }

    @Override
    public void registerItem(ResourceLocation id, Supplier<? extends Item> item) {
        Registry.register(BuiltInRegistries.ITEM, id, item.get());
    }

    @Override
    public void registerAttributes(Supplier<? extends EntityType<? extends LivingEntity>> type, Supplier<AttributeSupplier.Builder> attributes) {
        FabricDefaultAttributeRegistry.register(type.get(), attributes.get());
    }

    @Override
    public void addToCreativeTab(ResourceKey<CreativeModeTab> tab, Supplier<? extends ItemLike> item) {
        ItemGroupEvents.modifyEntriesEvent(tab).register(entries -> entries.accept(item.get()));
    }
}
