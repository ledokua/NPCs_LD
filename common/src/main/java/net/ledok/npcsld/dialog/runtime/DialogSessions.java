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
    /**
     * Players whose conversation just ended while they kept playing; next tick, the top parked
     * conversation (a quest step a side chat cut in on, most often) comes back for them. Only a live
     * close lands here — disconnect, server stop, pause and replacement-by-{@link #open} all pull the
     * session out of {@link #SESSIONS} first, so {@link #remove} sees nothing to mark.
     */
    private static final java.util.Set<UUID> PENDING_RESUME = ConcurrentHashMap.newKeySet();

    /** How long a quest's question that the player put aside stays away, in ticks. */
    private static final int ASK_AGAIN = 20 * 60;
    private static final java.util.Map<UUID, Integer> RESUME_AT = new ConcurrentHashMap<>();

    private DialogSessions() {}

    /**
     * Open a dialog for a player, replacing any active session — but one sitting in a wait is parked
     * first, not lost: clicking a shopkeeper mid-quest is a detour, and the quest step comes back
     * (via {@link #remove}'s pending-resume mark) the moment the detour ends.
     */
    public static DialogSession open(ServerPlayer player, @Nullable Entity npc, ResourceLocation graphId) {
        DialogSession old = SESSIONS.remove(player.getUUID());
        if (old != null) {
            parkWaiting(old);
            old.close();
        }
        Optional<ResourceLocation> style = npc instanceof NpcEntity n ? n.data().style() : Optional.empty();
        DialogSession session = new DialogSession(NEXT_ID.getAndIncrement(), player, npc, graphId, style);
        SESSIONS.put(player.getUUID(), session);
        net.ledok.npcsld.reputation.Reputations.meet(player, npc);
        session.start();
        if (!session.isClosed()) net.ledok.npcsld.api.DialogEvents.fireStarted(player, npc, graphId);
        return session;
    }

    /**
     * A quest goes on by itself: follow {@code port} out of its node {@code ref}. What has to be done is done at once, even
     * in the middle of another conversation; the first thing to be said, or waited for, comes when that one is over.
     *
     * @param errand {@code <quest>@<step>}, the step it goes on from
     */
    public static void background(ServerPlayer player, @Nullable UUID npc, net.ledok.npcsld.quest.QuestIndex.Ref ref, String port, String errand) {
        if (!player.isAlive()) { // what is given to the dead is lost with them: all of it waits for the respawn
            ParkedSessionsData.get(player.server).push(player.getUUID(), new ParkedSessionsData.Parked(ref.graph(), Optional.ofNullable(npc),
                    Optional.empty(), ref.path(), Optional.empty(), Optional.of(ref.node()), -1, java.util.List.of(), player.position(),
                    player.level().dimension(), true, Optional.of(errand), true, Optional.of(port)));
            PENDING_RESUME.add(player.getUUID());
            return;
        }
        boolean busy = SESSIONS.containsKey(player.getUUID());
        DialogSession session = new DialogSession(NEXT_ID.getAndIncrement(), player, npc, ref.graph(), errand.substring(0, errand.lastIndexOf('@')), busy);
        if (!busy) SESSIONS.put(player.getUUID(), session);
        session.startAt(ref, port);
        if (!busy && !session.isClosed()) net.ledok.npcsld.api.DialogEvents.fireStarted(player, session.npc(), ref.graph());
    }

    public static @Nullable DialogSession get(ServerPlayer player) {
        return SESSIONS.get(player.getUUID());
    }

    /** Whose conversation would be put away, and not simply closed, if they left this moment: it waits, or it is a quest's own walk. */
    static java.util.Set<UUID> unfinished() {
        java.util.Set<UUID> out = new java.util.HashSet<>();
        SESSIONS.forEach((uuid, s) -> { if (isUnfinished(s)) out.add(uuid); });
        return out;
    }

    /** That conversation as it would be put away this moment, or null. */
    static ParkedSessionsData.@Nullable Parked unfinished(UUID player) {
        DialogSession s = SESSIONS.get(player);
        return s != null && isUnfinished(s) ? s.snapshotParked() : null;
    }

    private static boolean isUnfinished(DialogSession s) { return s.isWaiting() || s.errand() != null; }

    static void remove(DialogSession session) {
        if (SESSIONS.remove(session.player().getUUID(), session)) {
            // Deferred a tick rather than resumed here: this runs mid-close(), and the Close payload,
            // the ended event and the caller's own bookkeeping should all land before a new line does.
            PENDING_RESUME.add(session.player().getUUID());
        }
    }

    /** Server stopping: park every conversation sitting in a wait, close the rest. */
    public static void closeAll() {
        PENDING_RESUME.clear();
        RESUME_AT.clear();
        for (DialogSession s : java.util.List.copyOf(SESSIONS.values())) {
            SESSIONS.remove(s.player().getUUID(), s); // out of the map first: shutdown must not auto-resume
            parkWaiting(s);
            s.close();
        }
        SESSIONS.clear();
    }

    /** Server tick: brings parked conversations back after an interruption, resumes sessions in a wait. */
    public static void tick(net.minecraft.server.MinecraftServer server) {
        if (!RESUME_AT.isEmpty()) {
            RESUME_AT.entrySet().removeIf(e -> {
                boolean due = e.getValue() <= server.getTickCount();
                if (due) PENDING_RESUME.add(e.getKey());
                return due;
            });
        }
        if (!PENDING_RESUME.isEmpty()) {
            for (UUID uuid : java.util.List.copyOf(PENDING_RESUME)) {
                ServerPlayer player = server.getPlayerList().getPlayer(uuid);
                if (player != null && !player.isAlive()) continue; // after the respawn
                PENDING_RESUME.remove(uuid);
                if (player != null) afterRespawn(player);
                // A player who left keeps the record for their next join; one already talking again
                // keeps it for when that conversation ends. resumeParked no-ops on an empty stack.
                if (player != null && !SESSIONS.containsKey(uuid)) resumeParked(player);
            }
        }
        if (SESSIONS.isEmpty()) return;
        long now = server.getTickCount();
        for (DialogSession s : SESSIONS.values()) s.tickWait(now);
        if (now % 20 == 0) {
            for (DialogSession s : java.util.List.copyOf(SESSIONS.values())) if (s.onlyWaits()) letQuestSpeak(s);
        }
    }

    /**
     * A Wait For can stand for days. What a quest has to say meanwhile doesn't wait that long: the wait steps aside, and
     * comes back as it was when the quest has said it.
     */
    private static void letQuestSpeak(DialogSession waits) {
        ServerPlayer player = waits.player();
        ParkedSessionsData store = ParkedSessionsData.get(player.server);
        if (!player.isAlive() || !store.hasUnsaid(player.getUUID())) return;
        SESSIONS.remove(player.getUUID(), waits); // out of the map first: it must not come straight back
        parkWaiting(waits);
        waits.close();
        store.raiseUnsaid(player.getUUID());
        resumeParked(player);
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
        if (store.peek(player.getUUID()) == null) return;
        if (player.isAlive()) {
            afterRespawn(player);
            if (!SESSIONS.containsKey(player.getUUID())) resumeParked(player);
        } else PENDING_RESUME.add(player.getUUID()); // left on the death screen, and back on it
    }

    /** Pushes {@code s}'s parked record if it is sitting in a wait; anything else is not worth keeping. */
    private static void parkWaiting(DialogSession s) {
        if (!isUnfinished(s)) return;
        ParkedSessionsData.Parked snapshot = s.snapshotParked();
        if (snapshot == null) return;
        ParkedSessionsData.get(s.player().serverLevel().getServer()).push(s.player().getUUID(), snapshot);
    }

    // ---------------------------------------------------------------- pause / continue / end

    /** {@code /npcs_ld dialog pause}: put the active conversation away, whatever state it is in. */
    public static boolean pause(ServerPlayer player) {
        DialogSession s = SESSIONS.get(player.getUUID());
        if (s == null) return false;
        ParkedSessionsData.Parked snapshot = s.snapshotParked();
        if (snapshot == null) return false;
        SESSIONS.remove(player.getUUID(), s); // before close(): pausing must not mark a pending resume
        ParkedSessionsData.get(player.serverLevel().getServer()).push(player.getUUID(), snapshot);
        s.close();
        return true;
    }

    /**
     * {@code /npcs_ld dialog continue}, the join hook and the after-interruption resume: bring the most
     * recently parked conversation back exactly where it stood. Each record tried is consumed — one that
     * no longer fits the dialog (the graph was edited meanwhile) is dropped with a log line and the next one
     * down gets its turn. One whose dialog isn't there at all stays: a file that is missing or broken today
     * can be back tomorrow.
     */
    public static boolean resumeParked(ServerPlayer player) {
        ParkedSessionsData store = ParkedSessionsData.get(player.serverLevel().getServer());
        if (store.peek(player.getUUID()) == null) return false;
        DialogSession old = SESSIONS.remove(player.getUUID());
        if (old != null) old.close();
        java.util.List<ParkedSessionsData.Parked> unreadable = new java.util.ArrayList<>();
        try {
            return resumeNext(player, store, unreadable);
        } finally {
            store.putBack(player.getUUID(), unreadable);
        }
    }

    private static boolean resumeNext(ServerPlayer player, ParkedSessionsData store, java.util.List<ParkedSessionsData.Parked> unreadable) {
        ParkedSessionsData.Parked parked;
        while ((parked = store.pop(player.getUUID())) != null) {
            if (parked.errand().isPresent() && !stillDue(player, parked.errand().get())) continue;
            if (!net.ledok.npcsld.dialog.DialogManager.get().isWhole(parked.graph())) {
                unreadable.add(parked);
                continue;
            }
            DialogSession session = new DialogSession(NEXT_ID.getAndIncrement(), player, parked);
            // In the map before it moves: what it does may look for the player's conversation, or start another quest.
            SESSIONS.put(player.getUUID(), session);
            if (!session.restoreParked(parked)) {
                SESSIONS.remove(player.getUUID(), session);
                net.ledok.npcsld.NpcsLd.LOGGER.info("Dropping parked conversation {} for {}: the dialog moved on",
                        parked.graph(), player.getGameProfile().getName());
                parked.errand().ifPresent(e -> net.ledok.npcsld.quest.QuestEngine.walkLost(player, e));
                continue;
            }
            if (session.isClosed()) continue; // one put away unbegun may have had nothing to say after all
            // Deeper copies of the same conversation are stale now. A quest's own line is no such copy.
            if (parked.errand().isEmpty()) store.dropGraph(player.getUUID(), parked.graph());
            net.ledok.npcsld.api.DialogEvents.fireStarted(player, session.npc(), parked.graph());
            return true;
        }
        return false;
    }

    /** What quests kept for a dead player, done as for a living one: at once, whatever conversation is open; only what there is to say waits. */
    private static void afterRespawn(ServerPlayer player) {
        ParkedSessionsData store = ParkedSessionsData.get(player.server);
        for (ParkedSessionsData.Parked p : store.takeUnbegun(player.getUUID())) {
            String errand = p.errand().orElse(""), port = p.port().orElse("");
            if (errand.isEmpty() || !stillDue(player, errand)) continue;
            if (!net.ledok.npcsld.dialog.DialogManager.get().isWhole(p.graph())) {
                store.putBack(player.getUUID(), java.util.List.of(p));
                continue;
            }
            var ref = new net.ledok.npcsld.quest.QuestIndex.Ref(p.graph(), p.groupPath(), p.lineNode().orElse(""));
            if (DialogSession.has(ref)) {
                background(player, p.npc().orElse(null), ref, port, errand);
            } else {
                net.ledok.npcsld.NpcsLd.LOGGER.info("Dropping what {} had to follow in {} for {}: the dialog moved on", errand, p.graph(), player.getGameProfile().getName());
                net.ledok.npcsld.quest.QuestEngine.walkLost(player, errand);
            }
        }
    }

    /** A quest's own walk goes on only while the quest is where the walk left it. */
    private static boolean stillDue(ServerPlayer player, String errand) {
        int at = errand.lastIndexOf('@');
        return net.ledok.npcsld.dialog.PlayerFlagsData.get(player.server).forPlayer(player.getUUID())
                .get(errand.substring(0, at)).orElse("").equals(errand.substring(at + 1));
    }

    /**
     * {@code /npcs_ld dialog end}: close the active conversation and delete every parked one. A quest that was on its way by
     * itself takes that way again from its beginning.
     */
    public static boolean end(ServerPlayer player) {
        // The stack goes first so the close's pending-resume mark finds nothing to bring back.
        java.util.List<ParkedSessionsData.Parked> gone = new java.util.ArrayList<>(ParkedSessionsData.get(player.serverLevel().getServer()).clear(player.getUUID()));
        DialogSession s = SESSIONS.get(player.getUUID());
        ParkedSessionsData.Parked live = s == null || s.errand() == null ? null : s.snapshotParked();
        if (live != null) gone.add(live);
        if (s != null) s.close();
        for (ParkedSessionsData.Parked p : gone) p.errand().ifPresent(e -> net.ledok.npcsld.quest.QuestEngine.walkLost(player, e));
        return s != null || !gone.isEmpty();
    }

    // ---------------------------------------------------------------- payload handlers (server thread)

    public static void handleChoose(ServerPlayer player, DialogPayloads.Choose payload) {
        DialogSession s = get(player);
        if (s != null && s.id() == payload.sessionId()) s.choose(payload.viewId(), payload.optionIndex());
    }

    public static void handleCloseRequest(ServerPlayer player, DialogPayloads.CloseRequest payload) {
        DialogSession s = get(player);
        if (s == null || s.id() != payload.sessionId()) return;
        if (s.errand() == null) { s.close(); return; }
        // A quest's own line put aside: one that only needed reading is read, one that wants an answer comes back later.
        if (s.canContinue()) { s.choose(s.viewId(), DialogPayloads.Choose.CONTINUE); return; }
        SESSIONS.remove(player.getUUID(), s); // out of the map first: it must not come straight back
        parkWaiting(s);
        s.close();
        RESUME_AT.put(player.getUUID(), player.server.getTickCount() + ASK_AGAIN);
    }

    public static void handleWatchSatisfied(ServerPlayer player, DialogPayloads.WatchSatisfied payload) {
        DialogSession s = get(player);
        if (s != null && s.id() == payload.sessionId()) s.handleWatchSatisfied(payload.watchId());
    }
}
