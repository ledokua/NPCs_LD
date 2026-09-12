package net.ledok.npcsld.dialog.runtime;

import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.npcsld.npc.NpcEntity;

import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Registry of active sessions, one per player. Loader glue routes C2S payloads here. */
public final class DialogSessions {
    private static final Map<UUID, DialogSession> SESSIONS = new ConcurrentHashMap<>();
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);

    private DialogSessions() {}

    /** Open a dialog for a player, replacing any active session. */
    public static DialogSession open(ServerPlayer player, @Nullable Entity npc, ResourceLocation graphId) {
        DialogSession old = SESSIONS.remove(player.getUUID());
        if (old != null) old.close();
        Optional<ResourceLocation> style = npc instanceof NpcEntity n ? n.data().style() : Optional.empty();
        DialogSession session = new DialogSession(NEXT_ID.getAndIncrement(), player, npc, graphId, style);
        SESSIONS.put(player.getUUID(), session);
        session.start();
        if (!session.isClosed()) net.ledok.npcsld.api.DialogEvents.fireStarted(player, npc, graphId);
        return session;
    }

    public static @Nullable DialogSession get(ServerPlayer player) {
        return SESSIONS.get(player.getUUID());
    }

    static void remove(DialogSession session) {
        SESSIONS.remove(session.player().getUUID(), session);
    }

    public static void closeAll() {
        SESSIONS.values().forEach(DialogSession::close);
        SESSIONS.clear();
    }

    /** Server tick: resumes sessions paused on Wait nodes. */
    public static void tick(net.minecraft.server.MinecraftServer server) {
        if (SESSIONS.isEmpty()) return;
        long now = server.getTickCount();
        for (DialogSession s : SESSIONS.values()) s.tickWait(now);
    }

    /** Called when a player disconnects. */
    public static void onDisconnect(ServerPlayer player) {
        DialogSession s = SESSIONS.remove(player.getUUID());
        if (s != null) s.close();
    }

    // ---------------------------------------------------------------- payload handlers (server thread)

    public static void handleChoose(ServerPlayer player, DialogPayloads.Choose payload) {
        DialogSession s = get(player);
        if (s != null && s.id() == payload.sessionId()) s.choose(payload.viewId(), payload.optionIndex());
    }

    public static void handleCloseRequest(ServerPlayer player, DialogPayloads.CloseRequest payload) {
        DialogSession s = get(player);
        if (s != null && s.id() == payload.sessionId()) s.close();
    }

    public static void handleWatchSatisfied(ServerPlayer player, DialogPayloads.WatchSatisfied payload) {
        DialogSession s = get(player);
        if (s != null && s.id() == payload.sessionId()) s.handleWatchSatisfied(payload.watchId());
    }
}
