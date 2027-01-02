package net.ledok.npcsld.client.npc;

import com.mojang.blaze3d.vertex.PoseStack;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.npc.NpcEntity;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.entity.layers.ElytraLayer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.resources.ResourceLocation;

/**
 * Renders NPCs with the player model, swapping classic/slim per entity and applying the sitting offset.
 * Size comes from the entity's scale attribute, which {@link LivingEntityRenderer} applies itself.
 */
public class NpcRenderer extends LivingEntityRenderer<NpcEntity, NpcModel> {
    private final NpcModel classic;
    private final NpcModel slim;

    public NpcRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new NpcModel(ctx.bakeLayer(ModelLayers.PLAYER), false), 0.5f);
        this.classic = this.model;
        this.slim = new NpcModel(ctx.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        // Same layer stack as the player renderer: worn armor (the armor layer copies the body pose, so
        // it follows custom NPC poses too), elytra, then blocks/skulls on the head and held items.
        addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidArmorModel<>(ctx.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidArmorModel<>(ctx.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                ctx.getModelManager()));
        addLayer(new ElytraLayer<>(this, ctx.getModelSet()));
        addLayer(new CustomHeadLayer<>(this, ctx.getModelSet(), ctx.getItemInHandRenderer()));
        addLayer(new ItemInHandLayer<>(this, ctx.getItemInHandRenderer()));
    }

    /** Per-NPC display entity for mob models; weak keys so removed NPCs free their dummies. */
    private static final java.util.Map<NpcEntity, net.minecraft.world.entity.LivingEntity> MOB_DUMMIES =
            new java.util.WeakHashMap<>();
    /** Mob models that can't be created or threw while drawn: their NPCs get the player model. */
    private static final java.util.Set<ResourceLocation> UNDRAWABLE = new java.util.HashSet<>();

    /**
     * Let go of the display entities of every other world. Each holds its world, which holds the NPC that is its weak key,
     * so none of them would ever go by itself.
     */
    public static void keepDummiesOf(@org.jetbrains.annotations.Nullable net.minecraft.world.level.Level level) {
        MOB_DUMMIES.values().removeIf(mob -> mob.level() != level);
    }

    public static void onDisconnected() {
        MOB_DUMMIES.clear();
        UNDRAWABLE.clear();
    }

    private static void undrawable(ResourceLocation type, @org.jetbrains.annotations.Nullable Throwable why) {
        if (UNDRAWABLE.add(type)) NpcsLd.LOGGER.error("An NPC can't be drawn as {}; it gets the player model", type, why);
    }

    @Override
    public void render(NpcEntity npc, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        var data = npc.data();
        if (data.mobModel().isPresent() && !UNDRAWABLE.contains(data.mobModel().get())) {
            ResourceLocation type = data.mobModel().get();
            var mob = mobDummy(npc, type);
            if (mob != null && renderAsMob(npc, type, mob, yaw, partialTick, pose, buffers, light)) return;
        }
        NpcSkins.Resolved skin = NpcSkins.resolve(data.skin(), data.model());
        this.model = skin.slim() ? slim : classic;
        // Slots marked hidden render bare: stash the stacks around the render (client-side only).
        var hidden = data.hiddenEquipment();
        net.minecraft.world.item.ItemStack[] stash = null;
        if (!hidden.isEmpty()) {
            var slots = net.minecraft.world.entity.EquipmentSlot.values();
            stash = new net.minecraft.world.item.ItemStack[slots.length];
            for (var slot : slots) {
                if (hidden.contains(slot)) {
                    stash[slot.ordinal()] = npc.getItemBySlot(slot);
                    npc.setItemSlot(slot, net.minecraft.world.item.ItemStack.EMPTY);
                }
            }
        }
        try {
            super.render(npc, yaw, partialTick, pose, buffers, light);
        } finally {
            if (stash != null) {
                var slots = net.minecraft.world.entity.EquipmentSlot.values();
                for (var slot : slots) if (stash[slot.ordinal()] != null) npc.setItemSlot(slot, stash[slot.ordinal()]);
            }
        }
    }

    /** The cached display entity of the requested type (living types only), or null. */
    private static net.minecraft.world.entity.LivingEntity mobDummy(NpcEntity npc, ResourceLocation typeId) {
        var cached = MOB_DUMMIES.get(npc);
        if (cached != null && typeId.equals(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(cached.getType()))
                && cached.level() == npc.level()) {
            return cached;
        }
        var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(typeId).orElse(null);
        if (type == null) return null;
        net.minecraft.world.entity.Entity created;
        try {
            created = type.create(npc.level());
        } catch (Exception | LinkageError e) { // a mob of any mod, outside its normal life
            undrawable(typeId, e);
            return null;
        }
        if (!(created instanceof net.minecraft.world.entity.LivingEntity living)) {
            if (created != null) created.discard();
            undrawable(typeId, null);
            return null;
        }
        MOB_DUMMIES.put(npc, living);
        return living;
    }

    /** Mirror the NPC's state onto the display entity and let that mob's own renderer draw it; false if it can't. */
    private boolean renderAsMob(NpcEntity npc, ResourceLocation type, net.minecraft.world.entity.LivingEntity mob, float yaw,
                                float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        pose.pushPose();
        PoseStack.Pose own = pose.last();
        try {
            drawMob(npc, mob, yaw, partialTick, pose, buffers, light);
        } catch (Exception | LinkageError e) {
            while (pose.last() != own && !pose.clear()) pose.popPose(); // what it left pushed
            MOB_DUMMIES.remove(npc);
            undrawable(type, e);
            return false;
        } finally {
            pose.popPose();
        }
        // The dummy has no name; the NPC's own tag still applies (unscaled, so it stays readable).
        if (shouldShowName(npc)) renderNameTag(npc, npc.getDisplayName(), pose, buffers, light, partialTick);
        return true;
    }

    private static void drawMob(NpcEntity npc, net.minecraft.world.entity.LivingEntity mob, float yaw, float partialTick,
                                PoseStack pose, MultiBufferSource buffers, int light) {
        mob.setPos(npc.getX(), npc.getY(), npc.getZ());
        mob.yBodyRot = npc.yBodyRot;
        mob.yBodyRotO = npc.yBodyRotO;
        mob.yHeadRot = npc.yHeadRot;
        mob.yHeadRotO = npc.yHeadRotO;
        mob.setYRot(npc.getYRot());
        mob.yRotO = npc.yRotO;
        mob.setXRot(npc.getXRot());
        mob.xRotO = npc.xRotO;
        mob.tickCount = npc.tickCount; // idle animations keep moving
        var hidden = npc.data().hiddenEquipment();
        for (var slot : net.minecraft.world.entity.EquipmentSlot.values()) {
            mob.setItemSlot(slot, hidden.contains(slot)
                    ? net.minecraft.world.item.ItemStack.EMPTY : npc.getItemBySlot(slot).copy());
        }
        // The dummy keeps its own (unit) scale attribute, so the NPC's scale is applied by hand here.
        float s = npc.getScale();
        if (s != 1) pose.scale(s, s, s);
        var dispatcher = net.minecraft.client.Minecraft.getInstance().getEntityRenderDispatcher();
        dispatcher.getRenderer(mob).render(mob, yaw, partialTick, pose, buffers, light);
    }

    @Override
    protected void scale(NpcEntity npc, PoseStack pose, float partialTick) {
        pose.scale(0.9375f, 0.9375f, 0.9375f); // the player model's usual shrink; entity scale is already on the stack
    }

    @Override
    protected void setupRotations(NpcEntity npc, PoseStack pose, float bob, float yBodyRot, float partialTick, float scale) {
        super.setupRotations(npc, pose, bob, yBodyRot, partialTick, scale);
        if (npc.isSitting()) pose.translate(0, -0.6, 0); // the stack is already scaled, so this follows the size
    }

    @Override
    public ResourceLocation getTextureLocation(NpcEntity npc) {
        var data = npc.data();
        return NpcSkins.resolve(data.skin(), data.model()).texture();
    }

    /** Set while the editor draws its preview: the floating nameplate has no place in a GUI box. */
    public static boolean suppressName;

    @Override
    protected boolean shouldShowName(NpcEntity npc) {
        return !suppressName && npc.data().nameVisible() && super.shouldShowName(npc);
    }
}
