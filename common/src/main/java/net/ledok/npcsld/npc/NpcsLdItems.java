package net.ledok.npcsld.npc;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.platform.RegistryHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SpawnEggItem;

public final class NpcsLdItems {
    private static SpawnEggItem npcSpawnEgg;
    private static NpcWandItem npcWand;

    private NpcsLdItems() {}

    /** Built on first use, never in a static initializer: see {@link RegistryHelper}. */
    public static SpawnEggItem npcSpawnEgg() {
        if (npcSpawnEgg == null) npcSpawnEgg = new SpawnEggItem(NpcsLdEntities.npc(), 0x5C4033, 0xE0C090, new Item.Properties());
        return npcSpawnEgg;
    }

    public static NpcWandItem npcWand() {
        if (npcWand == null) npcWand = new NpcWandItem(new Item.Properties().stacksTo(1));
        return npcWand;
    }

    public static void register() {
        RegistryHelper.INSTANCE.registerItem(NpcsLd.id("npc_spawn_egg"), NpcsLdItems::npcSpawnEgg);
        RegistryHelper.INSTANCE.registerItem(NpcsLd.id("npc_wand"), NpcsLdItems::npcWand);
        RegistryHelper.INSTANCE.addToCreativeTab(RegistryHelper.tab(ResourceLocation.withDefaultNamespace("spawn_eggs")), NpcsLdItems::npcSpawnEgg);
        RegistryHelper.INSTANCE.addToCreativeTab(RegistryHelper.tab(ResourceLocation.withDefaultNamespace("tools_and_utilities")), NpcsLdItems::npcWand);
    }
}
