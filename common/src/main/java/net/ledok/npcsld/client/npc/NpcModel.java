package net.ledok.npcsld.client.npc;

import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.npcsld.npc.NpcPose;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import java.util.EnumMap;
import java.util.Map;

/** Player model that applies the NPC's pose (rotations, pivot offsets, scales, hidden parts) after the normal animation. */
public class NpcModel extends PlayerModel<NpcEntity> {
    /** Rest pivots, captured once: the model instance is shared, so offsets must be absolute, not additive. */
    private final Map<NpcPose.Part, Vector3f> basePivots = new EnumMap<>(NpcPose.Part.class);

    public NpcModel(ModelPart root, boolean slim) {
        super(root, slim);
        for (NpcPose.Part p : NpcPose.Part.values()) {
            ModelPart part = part(p);
            basePivots.put(p, new Vector3f(part.x, part.y, part.z));
        }
    }

    @Override
    public void setupAnim(NpcEntity npc, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        NpcPose pose = npc.data().pose();
        this.riding = pose.kind() == NpcPose.Kind.SITTING;
        // The model instance is shared by every NPC and vanilla only writes the axes it animates, so a custom
        // rotation / offset / scale on an axis it ignores would leak into every other NPC. Start clean.
        for (NpcPose.Part p : NpcPose.Part.values()) {
            ModelPart part = part(p);
            part.xRot = 0; part.yRot = 0; part.zRot = 0;
            Vector3f base = basePivots.get(p);
            part.x = base.x; part.y = base.y; part.z = base.z;
            part.xScale = 1; part.yScale = 1; part.zScale = 1;
        }
        super.setupAnim(npc, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);

        if (pose.kind() == NpcPose.Kind.CUSTOM) {
            pose.rotations().forEach((part, deg) -> {
                ModelPart mp = part(part);
                mp.xRot = deg.x * Mth.DEG_TO_RAD;
                mp.yRot = deg.y * Mth.DEG_TO_RAD;
                mp.zRot = deg.z * Mth.DEG_TO_RAD;
            });
            pose.positions().forEach((part, off) -> {
                ModelPart mp = part(part);
                Vector3f base = basePivots.get(part);
                mp.x = base.x + off.x;
                mp.y = base.y + off.y;
                mp.z = base.z + off.z;
            });
            pose.scales().forEach((part, s) -> {
                ModelPart mp = part(part);
                mp.xScale = s.x;
                mp.yScale = s.y;
                mp.zScale = s.z;
            });
        }
        // Hidden parts apply in every pose kind; reset first because the model is shared.
        for (NpcPose.Part p : NpcPose.Part.values()) {
            boolean visible = !pose.hidden().contains(p);
            part(p).visible = visible;
            overlay(p).visible = visible;
        }
        // Re-sync overlays, which super copied before our overrides (copyFrom carries pos, rot and scale).
        hat.copyFrom(head);
        jacket.copyFrom(body);
        leftSleeve.copyFrom(leftArm);
        rightSleeve.copyFrom(rightArm);
        leftPants.copyFrom(leftLeg);
        rightPants.copyFrom(rightLeg);
    }

    private ModelPart part(NpcPose.Part part) {
        return switch (part) {
            case HEAD -> head;
            case BODY -> body;
            case RIGHT_ARM -> rightArm;
            case LEFT_ARM -> leftArm;
            case RIGHT_LEG -> rightLeg;
            case LEFT_LEG -> leftLeg;
        };
    }

    private ModelPart overlay(NpcPose.Part part) {
        return switch (part) {
            case HEAD -> hat;
            case BODY -> jacket;
            case RIGHT_ARM -> rightSleeve;
            case LEFT_ARM -> leftSleeve;
            case RIGHT_LEG -> rightPants;
            case LEFT_LEG -> leftPants;
        };
    }
}
