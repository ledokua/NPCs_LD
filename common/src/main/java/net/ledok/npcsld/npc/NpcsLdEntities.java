package net.ledok.npcsld.npc;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.platform.RegistryHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class NpcsLdEntities {
    private static EntityType<NpcEntity> npc;

    private NpcsLdEntities() {}

    /** Built on first use, never in a static initializer: see {@link RegistryHelper}. */
    public static EntityType<NpcEntity> npc() {
        if (npc == null) {
            npc = EntityType.Builder.of(NpcEntity::new, MobCategory.MISC)
                    .sized(0.6f, 1.95f)
                    .eyeHeight(1.62f)
                    .clientTrackingRange(10)
                    .build(NpcsLd.id("npc").toString());
        }
        return npc;
    }

    public static void register() {
        RegistryHelper.INSTANCE.registerEntityType(NpcsLd.id("npc"), NpcsLdEntities::npc);
        RegistryHelper.INSTANCE.registerAttributes(NpcsLdEntities::npc, NpcEntity::createAttributes);
    }
}
