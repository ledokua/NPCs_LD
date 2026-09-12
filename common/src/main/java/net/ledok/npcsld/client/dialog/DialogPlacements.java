package net.ledok.npcsld.client.dialog;

import net.ledok.vectorlib.client.canvas.Anchor;
import net.ledok.vectorlib.client.presentation.Placement;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/** Converts a style placement into a VectorLib {@link Placement} for a given NPC entity id. */
public final class DialogPlacements {
    private DialogPlacements() {}

    public static Placement of(DialogStyle.Placement p, int npcEntityId) {
        Supplier<Vec3> target = npcTarget(npcEntityId, p.npcOffset());
        boolean haveNpc = npcEntityId >= 0;
        return switch (p.mode()) {
            case WORLD_ANCHORED -> haveNpc
                    ? new Placement.WorldAnchored(target, Anchor.BOTTOM_CENTER, p.scale(), p.clampMargin(), false)
                    : screen(p);
            case IN_WORLD -> haveNpc
                    ? new Placement.InWorld(target, Anchor.BOTTOM_CENTER, p.worldScale(), true, 0, 0, p.depthTest())
                    : screen(p);
            case SCREEN, PINNED -> screen(p); // pinned differs in input handling, not in where it draws
        };
    }

    static Placement.Screen screen(DialogStyle.Placement p) {
        return new Placement.Screen(p.screenAnchor(), p.offsetX(), p.offsetY(), p.screenAnchor(), p.scale());
    }

    private static Supplier<Vec3> npcTarget(int entityId, Vec3 offset) {
        return () -> {
            Entity e = entity(entityId);
            if (e == null) return null;
            float pt = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
            return e.getPosition(pt).add(offset.x, offset.y + (e.getBbHeight() - 1.8) , offset.z);
        };
    }

    static @Nullable Entity entity(int id) {
        var level = Minecraft.getInstance().level;
        return level == null || id < 0 ? null : level.getEntity(id);
    }
}
