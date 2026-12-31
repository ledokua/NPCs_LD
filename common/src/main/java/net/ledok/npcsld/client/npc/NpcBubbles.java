package net.ledok.npcsld.client.npc;

import net.ledok.npcsld.client.dialog.DialogStyle;
import net.ledok.npcsld.client.dialog.DialogStyles;
import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.vectorlib.client.canvas.Path2D;
import net.ledok.vectorlib.client.canvas.ShapeNode;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.presentation.CanvasOverlay;
import net.ledok.vectorlib.client.presentation.Placement;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Speech bubbles above NPCs (ambient dialogs): billboard canvases following the entity, auto-expiring.
 * <p>
 * Their look comes from the {@code bubble} section of a resource-pack style — the one the node overrides
 * with, or the NPC's own dialog style. Every field has a default, so a style that says nothing about
 * bubbles still draws the built-in one.
 */
public final class NpcBubbles {
    private record Bubble(CanvasOverlay.Handle handle, Entity entity, long expireAtMs) {}

    private static final Map<Integer, Bubble> ACTIVE = new HashMap<>();

    private NpcBubbles() {}

    public static void show(DialogPayloads.NpcBubble payload) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getEntity(payload.entityId()) instanceof NpcEntity npc)) return;
        hide(payload.entityId());

        DialogStyle.Bubble style = DialogStyles.get().resolve(payload.style().orElse(null)).bubble();
        net.minecraft.network.chat.Component shown = net.ledok.npcsld.client.watch.ClientKeyText.apply(payload.text(), true, style.itemLight(),
                net.ledok.npcsld.client.dialog.InlineIcons.NpcFace.of(npc)); // {npc_head}: the bubble's own NPC
        VectorCanvas canvas = canvas(style, shown);

        float lift = style.yOffset();
        CanvasOverlay.Handle handle = CanvasOverlay.show(canvas, Placement.InWorld.billboard(
                () -> npc.isRemoved() ? null : npc.position().add(0, npc.getBbHeight() + lift, 0),
                style.worldScale()).depthTest(!payload.seeThrough()));
        ACTIVE.put(payload.entityId(), new Bubble(handle, npc, System.currentTimeMillis() + payload.durationTicks() * 50L));
    }

    /**
     * A bubble's canvas — body, tail and text — for text the client passes have already run on. Shared with the
     * editor's text preview, so a bubble previews exactly as it wraps above the NPC.
     */
    public static VectorCanvas canvas(DialogStyle.Bubble style, net.minecraft.network.chat.Component shown) {
        var font = Minecraft.getInstance().font;
        TextNode text = TextNode.of(shown)
                .maxWidth((int) style.maxWidth())
                .scale(style.textScale())
                .color(style.textColor());
        // A picture or item on a line of its own is laid out across the wrap width, and the text measures that wide.
        float w = text.width(font) + style.paddingX() * 2;
        float h = text.height(font) + style.paddingY() * 2;
        float tail = Math.max(0, style.tailHeight());

        VectorCanvas canvas = VectorCanvas.create(w, h + tail);
        if (style.panel().isPresent()) {
            canvas.add(style.panel().get().create(0, 0, w, h));
        } else {
            ShapeNode body = Shapes.roundRect(0, 0, w, h, style.cornerRadius()).fill(style.fill());
            if (style.strokeWidth() > 0) body.stroke(Stroke.of(style.stroke(), style.strokeWidth()));
            canvas.add(body);
        }
        if (tail > 0 && style.tailWidth() > 0) {
            // A little pointer at the NPC. Filled to match the body so it reads as one shape.
            float half = style.tailWidth() / 2;
            canvas.add(ShapeNode.of(Path2D.create()
                    .moveTo(w / 2 - half, h).lineTo(w / 2, h + tail).lineTo(w / 2 + half, h).close())
                    .fill(style.fill()));
        }
        canvas.add(text.at(style.paddingX(), style.paddingY()));
        return canvas;
    }

    /** Whether this NPC has a bubble up right now. */
    public static boolean speaks(int entityId) {
        return ACTIVE.containsKey(entityId);
    }

    public static void hide(int entityId) {
        Bubble old = ACTIVE.remove(entityId);
        if (old != null) old.handle().hide();
    }

    /** Called once per frame from the client tick hook: expire bubbles and drop removed entities. */
    public static void tick() {
        if (ACTIVE.isEmpty()) return;
        long now = System.currentTimeMillis();
        Iterator<Bubble> it = ACTIVE.values().iterator();
        while (it.hasNext()) {
            Bubble b = it.next();
            if (now >= b.expireAtMs() || b.entity().isRemoved()
                    || Minecraft.getInstance().level != b.entity().level()) {
                b.handle().hide();
                it.remove();
            }
        }
    }
}
