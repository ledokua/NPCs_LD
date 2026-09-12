package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.client.npc.NpcRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Draws a live entity into a GUI rectangle. Like vanilla's inventory preview, but at a z far above the
 * editor's canvas layers (which step past vanilla's 50 and made the panel background swallow the model),
 * with the nameplate suppressed, and with an explicit yaw / pitch so the pose editor can orbit instead of
 * following the mouse.
 */
public final class EntityPreview {
    /** In front of every canvas primitive (z steps 0.02 from 0), below nothing we draw afterwards. */
    private static final float Z = 400;

    private EntityPreview() {}

    /** Vanilla-style: the entity turns toward the mouse. */
    public static void renderFollowMouse(GuiGraphics g, int x1, int y1, int x2, int y2, int scale,
                                         float mouseX, float mouseY, LivingEntity entity) {
        float cx = (x1 + x2) / 2f, cy = (y1 + y2) / 2f;
        float yaw = (float) Math.atan((cx - mouseX) / 40.0) * 20;
        float pitch = (float) Math.atan((cy - mouseY) / 40.0) * 20;
        render(g, x1, y1, x2, y2, scale, yaw, pitch, yaw, -pitch, entity);
    }

    /** Head offsets toward the mouse for a fixed-orbit view (the body stays where the user turned it). */
    public static float[] headTowardMouse(int x1, int y1, int x2, int y2, float mouseX, float mouseY) {
        float cx = (x1 + x2) / 2f, cy = (y1 + y2) / 2f;
        return new float[] {
                (float) Math.atan((cx - mouseX) / 40.0) * 35,
                (float) -Math.atan((cy - mouseY) / 40.0) * 25 };
    }

    /**
     * Orbit view: {@code yawDeg} spins the body, {@code pitchDeg} tilts the camera; the head is turned an
     * extra {@code headYawOff} / pitched {@code headPitchOff} (both 0 for a rigid pose).
     */
    public static void render(GuiGraphics g, int x1, int y1, int x2, int y2, int scale,
                              float yawDeg, float pitchDeg, float headYawOff, float headPitchOff, LivingEntity entity) {
        g.enableScissor(x1, y1, x2, y2);
        Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI);
        Quaternionf camera = new Quaternionf().rotateX(pitchDeg * Mth.DEG_TO_RAD);
        pose.mul(camera);

        float yBodyRot = entity.yBodyRot, yRot = entity.getYRot(), xRot = entity.getXRot();
        float yHeadRotO = entity.yHeadRotO, yHeadRot = entity.yHeadRot;
        entity.yBodyRot = 180 + yawDeg;
        entity.setYRot(180 + yawDeg + headYawOff);
        entity.setXRot(headPitchOff);
        entity.yHeadRot = entity.getYRot();
        entity.yHeadRotO = entity.getYRot();

        float entityScale = entity.getScale();
        Vector3f translate = new Vector3f(0, entity.getBbHeight() / 2f + 0.0625f * entityScale, 0);
        float cx = (x1 + x2) / 2f, cy = (y1 + y2) / 2f;

        var poseStack = g.pose();
        poseStack.pushPose();
        poseStack.translate(cx, cy, Z);
        poseStack.scale(scale / entityScale, scale / entityScale, -scale / entityScale);
        poseStack.translate(translate.x, translate.y, translate.z);
        poseStack.mulPose(pose);
        g.flush();
        com.mojang.blaze3d.platform.Lighting.setupForEntityInInventory();
        EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        dispatcher.overrideCameraOrientation(camera.conjugate(new Quaternionf()).rotateY((float) Math.PI));
        dispatcher.setRenderShadow(false);
        NpcRenderer.suppressName = true;
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        try {
            dispatcher.render(entity, 0, 0, 0, 0, 1, poseStack, buffers, 15728880);
        } finally {
            buffers.endBatch();
            NpcRenderer.suppressName = false;
            dispatcher.setRenderShadow(true);
        }
        poseStack.popPose();
        com.mojang.blaze3d.platform.Lighting.setupFor3DItems();

        entity.yBodyRot = yBodyRot;
        entity.setYRot(yRot);
        entity.setXRot(xRot);
        entity.yHeadRot = yHeadRot;
        entity.yHeadRotO = yHeadRotO;
        g.disableScissor();
    }

    /** Preview scale that fits the entity into a box height. */
    public static int fitScale(float boxHeight, LivingEntity entity) {
        return (int) Math.max(10, boxHeight * 0.42f / Math.max(0.5f, entity.getBbHeight()));
    }
}
