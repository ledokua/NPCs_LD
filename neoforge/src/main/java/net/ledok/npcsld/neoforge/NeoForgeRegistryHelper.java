package net.ledok.npcsld.neoforge;

import net.ledok.npcsld.platform.RegistryHelper;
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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Common code registers eagerly from the mod constructor; NeoForge only accepts registrations during its
 * events. Everything is queued here and flushed from the mod event bus ({@link NpcsLdNeoForge} subscribes it).
 */
public final class NeoForgeRegistryHelper implements RegistryHelper {
    private final Map<ResourceLocation, Supplier<? extends EntityType<?>>> entityTypes = new LinkedHashMap<>();
    private final Map<ResourceLocation, Supplier<? extends Item>> items = new LinkedHashMap<>();
    private final Map<Supplier<? extends EntityType<? extends LivingEntity>>, Supplier<AttributeSupplier.Builder>> attributes = new LinkedHashMap<>();
    private final Map<ResourceKey<CreativeModeTab>, List<Supplier<? extends ItemLike>>> tabs = new LinkedHashMap<>();

    @Override
    public <T extends Entity> void registerEntityType(ResourceLocation id, Supplier<EntityType<T>> type) {
        entityTypes.put(id, type);
    }

    @Override
    public void registerItem(ResourceLocation id, Supplier<? extends Item> item) {
        items.put(id, item);
    }

    @Override
    public void registerAttributes(Supplier<? extends EntityType<? extends LivingEntity>> type, Supplier<AttributeSupplier.Builder> builder) {
        attributes.put(type, builder);
    }

    @Override
    public void addToCreativeTab(ResourceKey<CreativeModeTab> tab, Supplier<? extends ItemLike> item) {
        tabs.computeIfAbsent(tab, k -> new ArrayList<>()).add(item);
    }

    /** The suppliers run here, inside the event, which is the only time NeoForge lets these objects be built. */
    @SubscribeEvent
    void onRegister(RegisterEvent event) {
        event.register(Registries.ENTITY_TYPE, helper -> entityTypes.forEach((id, type) -> helper.register(id, type.get())));
        event.register(Registries.ITEM, helper -> items.forEach((id, item) -> helper.register(id, item.get())));
    }

    @SubscribeEvent
    void onAttributes(EntityAttributeCreationEvent event) {
        attributes.forEach((type, builder) -> event.put(type.get(), builder.get().build()));
    }

    @SubscribeEvent
    void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        List<Supplier<? extends ItemLike>> entries = tabs.get(event.getTabKey());
        if (entries != null) entries.forEach(e -> event.accept(e.get()));
    }
}
