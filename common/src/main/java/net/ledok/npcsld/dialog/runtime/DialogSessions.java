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

    /** Server stopping: park every conversation sitting in a wait, close the rest. */
    public static void closeAll() {
        for (DialogSession s : SESSIONS.values()) {
            parkWaiting(s);
            s.close();
        }
        SESSIONS.clear();
    }

    /** Server tick: resumes sessions paused on Wait nodes. */
    public static void tick(net.minecraft.server.MinecraftServer server) {
        if (SESSIONS.isEmpty()) return;
        long now = server.getTickCount();
        for (DialogSession s : SESSIONS.values()) s.tickWait(now);
    }

    /**
     * Called when a player disconnects. A conversation parked in a wait is put away instead of lost —
     * a quest step must survive however long the player takes, relogs included; {@link #onJoin} picks
     * it back up. One mid-line is still simply closed: the next click starts the dialog over, and the
     * entry conditions route a returning player.
     */
    public static void onDisconnect(ServerPlayer player) {
        DialogSession s = SESSIONS.remove(player.getUUID());
        if (s == null) return;
        parkWaiting(s);
        s.close();
    }

    /** Called when a player joins: picks up the conversation parked at their last disconnect. */
    public static void onJoin(ServerPlayer player) {
        ParkedSessionsData store = ParkedSessionsData.get(player.serverLevel().getServer());
        if (store.peek(player.getUUID()) != null) resumeParked(player);
    }

    /** Writes {@code s}'s parked record if it is sitting in a wait; anything else is not worth keeping. */
    private static void parkWaiting(DialogSession s) {
        if (!s.isWaiting()) return;
        ParkedSessionsData.Parked snapshot = s.snapshotParked();
        if (snapshot == null) return;
        ParkedSessionsData.get(s.player().serverLevel().getServer()).put(s.player().getUUID(), snapshot);
    }

    // ---------------------------------------------------------------- pause / continue / end

    /** {@code /npcs_ld dialog pause}: put the active conversation away, whatever state it is in. */
    public static boolean pause(ServerPlayer player) {
        DialogSession s = SESSIONS.get(player.getUUID());
        if (s == null) return false;
        ParkedSessionsData.Parked snapshot = s.snapshotParked();
        if (snapshot == null) return false;
        ParkedSessionsData.get(player.serverLevel().getServer()).put(player.getUUID(), snapshot);
        s.close();
        return true;
    }

    /**
     * {@code /npcs_ld dialog continue} and the join hook: bring the parked conversation back exactly
     * where it stood. The record is consumed either way — one that no longer fits the dialog (the graph
     * was edited or deleted meanwhile) is dropped with a log line rather than kept around broken.
     */
    public static boolean resumeParked(ServerPlayer player) {
        ParkedSessionsData.Parked parked = ParkedSessionsData.get(player.serverLevel().getServer()).take(player.getUUID());
        if (parked == null) return false;
        DialogSession old = SESSIONS.remove(player.getUUID());
        if (old != null) old.close();
        DialogSession session = new DialogSession(NEXT_ID.getAndIncrement(), player, parked);
        if (!session.restoreParked(parked)) {
            net.ledok.npcsld.NpcsLd.LOGGER.info("Dropping parked conversation {} for {}: the dialog moved on",
                    parked.graph(), player.getGameProfile().getName());
            return false;
        }
        SESSIONS.put(player.getUUID(), session);
        net.ledok.npcsld.api.DialogEvents.fireStarted(player, session.npc(), parked.graph());
        return true;
    }

    /** {@code /npcs_ld dialog end}: close the active conversation and delete any parked one. */
    public static boolean end(ServerPlayer player) {
        DialogSession s = SESSIONS.get(player.getUUID());
        if (s != null) s.close();
        boolean hadParked = ParkedSessionsData.get(player.serverLevel().getServer()).remove(player.getUUID());
        return s != null || hadParked;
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
