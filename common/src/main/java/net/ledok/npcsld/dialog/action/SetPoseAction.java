package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.npcsld.npc.NpcPose;

/**
 * Sets the talking NPC's pose — a building block for emotes (sit down mid-conversation, stand back up).
 * {@code pose} names what the editor picked: "standing" / "sitting", "custom" (the NPC's own configured
 * pose), or a saved pose's name — the full pose data then travels in {@code data}, so the dialog file
 * stays self-contained. Custom animation clips can slot in here later.
 */
public record SetPoseAction(String pose, NpcPose data) implements Action {
    public static final MapCodec<SetPoseAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.optionalFieldOf("pose", "standing").forGetter(SetPoseAction::pose),
            NpcPose.CODEC.optionalFieldOf("data", NpcPose.STANDING).forGetter(SetPoseAction::data)
    ).apply(i, SetPoseAction::new));

    public static SetPoseAction standing() { return new SetPoseAction("standing", NpcPose.STANDING); }
    public static SetPoseAction sitting() { return new SetPoseAction("sitting", NpcPose.SITTING); }

    @Override
    public ActionType<?> type() { return ActionTypes.SET_POSE; }

    @Override
    public void execute(DialogContext ctx) {
        if (!(ctx.npc() instanceof NpcEntity npc)) return;
        switch (pose) {
            case "standing" -> npc.update(d -> d.withPose(d.pose().withKind(NpcPose.Kind.STANDING, d.pose().rotations())));
            case "sitting" -> npc.update(d -> d.withPose(d.pose().withKind(NpcPose.Kind.SITTING, d.pose().rotations())));
            case "custom" -> npc.update(d -> d.withPose(d.pose().withKind(NpcPose.Kind.CUSTOM, d.pose().rotations())));
            default -> npc.update(d -> d.withPose(data)); // a saved pose: apply its full data
        }
    }
}
