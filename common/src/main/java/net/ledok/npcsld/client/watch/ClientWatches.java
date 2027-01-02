package net.ledok.npcsld.client.watch;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.KeyCondition;
import net.ledok.npcsld.dialog.condition.ScreenOpenCondition;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.DialogPayloads;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

/**
 * The client half of client-reported wait_for conditions: the server ships the condition in a
 * {@link DialogPayloads.WatchCondition}, this watches it every frame (screens open included — that is the
 * point), and answers once with a {@link DialogPayloads.WatchSatisfied}. One watch at a time, like one
 * session at a time; any dialog update or close for the session drops it.
 */
public final class ClientWatches {
    private static @Nullable DialogPayloads.WatchCondition current;
    private static @Nullable Condition condition;
    /** Game tick a watched key was first seen down, or -1 while it is up. */
    private static long downSince = -1;
    private static boolean sent;

    private ClientWatches() {}

    public static void handle(DialogPayloads.WatchCondition payload) {
        current = null;
        condition = null;
        downSince = -1;
        sent = false;
        var parsed = Condition.CODEC.parse(DialogManager.ops(), JsonParser.parseString(payload.conditionJson())).result();
        if (parsed.isEmpty()) {
            // An addon condition this client build does not know; the wait can still time out server-side.
            NpcsLd.LOGGER.warn("Cannot watch condition (unknown on this client): {}", payload.conditionJson());
            return;
        }
        current = payload;
        condition = parsed.get();
    }

    /** The server moved on for this session (new line, or closed) — its watch is stale. */
    public static void clear(int sessionId) {
        if (current != null && current.sessionId() == sessionId) clearAll();
    }

    public static void clearAll() {
        current = null;
        condition = null;
        downSince = -1;
        sent = false;
    }

    /** Called every client tick (screens open or not; see {@code NpcsLdClient.clientTick}). */
    public static void tick() {
        DialogPayloads.WatchCondition watch = current;
        Condition c = condition;
        if (watch == null || c == null || sent) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) { clearAll(); return; }
        boolean pass = switch (c) {
            case KeyCondition k -> keyPass(k, mc);
            case ScreenOpenCondition s -> ClientScreenAliases.test(s.screen(), mc.screen);
            case net.ledok.npcsld.dialog.condition.PartShownCondition p -> net.ledok.vectorlib.client.presentation.Spotlight.isShown(p.part());
            default -> false;
        };
        if (pass) {
            sent = true;
            DialogNetwork.INSTANCE.sendToServer(new DialogPayloads.WatchSatisfied(watch.sessionId(), watch.watchId()));
        }
    }

    /**
     * Polls the actual key the mapping is bound to (via GLFW), not the mapping's click state — vanilla
     * only feeds mappings while no screen is open, and "pressed E, inventory opened" must still count.
     */
    private static boolean keyPass(KeyCondition k, Minecraft mc) {
        KeyMapping km = byName(k.key());
        if (km == null || km.isUnbound()) return false;
        InputConstants.Key key = InputConstants.getKey(km.saveString());
        long window = mc.getWindow().getWindow();
        boolean down = switch (key.getType()) {
            case KEYSYM -> InputConstants.isKeyDown(window, key.getValue());
            case MOUSE -> org.lwjgl.glfw.GLFW.glfwGetMouseButton(window, key.getValue()) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
            case SCANCODE -> km.isDown(); // GLFW has no code to ask it by; only while no screen is open
        };
        if (!down) {
            downSince = -1;
            return false;
        }
        long now = mc.level.getGameTime();
        if (downSince < 0) downSince = now;
        return now - downSince + 1 >= Math.max(1, k.heldTicks());
    }

    public static @Nullable KeyMapping byName(String name) {
        for (KeyMapping km : Minecraft.getInstance().options.keyMappings) {
            if (km.getName().equals(name)) return km;
        }
        return null;
    }
}
