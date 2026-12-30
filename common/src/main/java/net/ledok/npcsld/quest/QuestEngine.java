package net.ledok.npcsld.quest;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.api.QuestEvents;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.DialogFlags;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.CountingCondition;
import net.ledok.npcsld.dialog.condition.FlagCondition;
import net.ledok.npcsld.dialog.condition.ItemCondition;
import net.ledok.npcsld.dialog.condition.QuestCondition;
import net.ledok.npcsld.dialog.node.QuestEndNode;
import net.ledok.npcsld.dialog.node.QuestFailNode;
import net.ledok.npcsld.dialog.node.QuestNode;
import net.ledok.npcsld.dialog.node.QuestStartNode;
import net.ledok.npcsld.dialog.node.QuestStepNode;
import net.ledok.npcsld.dialog.runtime.AmbientContext;
import net.ledok.npcsld.dialog.runtime.DialogSessions;
import net.ledok.npcsld.quest.PlayerQuests.Progress;
import net.ledok.npcsld.quest.QuestIndex.Quest;
import net.ledok.npcsld.quest.QuestIndex.Step;
import net.ledok.npcsld.reputation.Reputations;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

/**
 * Runs the quests of {@link QuestIndex}: who may take what, how far everybody is, what ends it. The dialogs' quest nodes,
 * the commands and {@code api.Quests} all act through here. Server thread only.
 */
public final class QuestEngine {
    private QuestEngine() {}

    /** How often each player's objectives are looked at, in ticks. */
    private static final int LOOK = 10;
    /** How often the journal is made anew although nothing in the quests moved: a reputation or an NPC may have. */
    private static final int REFRESH = 40;

    /** Why a quest failed when no quest_fail node did it. */
    public static final String TIME = "time", DEATH = "death", CLOSED = "closed", TOLD = "told";

    // ---------------------------------------------------------------- where the player is

    static DialogFlags flags(ServerPlayer player) {
        return PlayerFlagsData.get(player.server).forPlayer(player.getUUID());
    }

    static DialogContext context(ServerPlayer player) { return new AmbientContext(player, null); }

    /** The step the flag says, 0 when the quest is not under way. A flag that is no number was not set by a quest. */
    private static int flagStep(ServerPlayer player, String quest) {
        String v = flags(player).get(quest).orElse("");
        try {
            double n = Double.parseDouble(v.trim());
            return n >= QuestNode.FIRST_STEP && n <= QuestNode.MAX_STEP ? (int) n : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static boolean flagIs(ServerPlayer player, String quest, String value) {
        return flags(player).get(quest).filter(value::equals).isPresent();
    }

    public static boolean active(ServerPlayer player, String quest) { return flagStep(player, quest) > 0; }
    public static boolean completed(ServerPlayer player, String quest) { return flagIs(player, quest, QuestNode.COMPLETED); }
    public static boolean failed(ServerPlayer player, String quest) { return flagIs(player, quest, QuestNode.FAILED); }
    public static int step(ServerPlayer player, String quest) { return flagStep(player, quest); }

    public static @Nullable Progress progress(ServerPlayer player, String quest) {
        return PlayerQuests.get(player.server).of(player.getUUID(), quest);
    }

    /** Whether the player could take it this moment. */
    public static boolean available(ServerPlayer player, Quest q) {
        if (!QuestSettings.get().quests() || q.start() == null || active(player, q.id())) return false;
        QuestStartNode.Rules rules = q.rules();
        Progress p = progress(player, q.id());
        long since = p == null ? Long.MAX_VALUE : System.currentTimeMillis() - p.endedAt;
        if (completed(player, q.id())) {
            if (rules.repeatAfter() < 0 || !QuestSettings.get().rules().repeats() || since < rules.repeatAfter() * 1000L) return false;
        } else if (failed(player, q.id())) {
            if (rules.retryAfter() < 0 || since < rules.retryAfter() * 1000L) return false;
        }
        for (String before : rules.after()) if (!completed(player, before)) return false;
        if (QuestSettings.get().rules().closes()) {
            for (String other : QuestIndex.get().closedBy(q.id())) if (active(player, other) || completed(player, other)) return false;
        }
        DialogContext ctx = context(player);
        for (Condition c : rules.requires()) if (!c.test(ctx)) return false;
        return true;
    }

    /** Whether it can be handed in somewhere: the step is done, nothing follows by itself, and an ending is in reach. */
    public static boolean ready(ServerPlayer player, Quest q) {
        Progress p = progress(player, q.id());
        Step step = q.step(flagStep(player, q.id()));
        return p != null && step != null && !step.advances() && fulfilled(p, step)
                && q.ends().stream().anyMatch(e -> e.from() <= step.number());
    }

    static boolean fulfilled(Progress p, Step step) {
        return p.met.length == step.stage().objectives().size() && step.stage().fulfilled(p.met);
    }

    public static boolean test(ServerPlayer player, QuestCondition c) {
        Quest q = QuestIndex.get().quest(c.quest());
        Progress p = progress(player, c.quest());
        boolean state = switch (c.state()) {
            case ANY -> true;
            case AVAILABLE -> q != null && available(player, q);
            case LOCKED -> !active(player, c.quest()) && (q == null || !available(player, q));
            case ACTIVE -> active(player, c.quest());
            case READY -> {
                if (q == null || !active(player, c.quest())) yield false;
                look(player, q, 0); // what was picked up a moment ago counts in this very conversation
                yield ready(player, q);
            }
            case COMPLETED -> completed(player, c.quest());
            case FAILED -> failed(player, c.quest());
        };
        return state && (c.step().isEmpty() || c.step().get() == flagStep(player, c.quest()))
                && (c.outcome().isEmpty() || completed(player, c.quest()) && p != null && c.outcome().get().equals(p.outcome))
                && (c.objective().isEmpty() || p != null && p.did.contains(c.objective().get()));
    }

    // ---------------------------------------------------------------- taking, going on, ending

    /** Take a quest from outside a conversation; false when the player can't have it. */
    public static boolean take(ServerPlayer player, String quest, @Nullable UUID giver) {
        Quest q = QuestIndex.get().quest(quest);
        return q != null && take(player, q, giver);
    }

    /** True when the player has the quest now, whether from this moment or from before. */
    public static boolean take(ServerPlayer player, Quest q, @Nullable UUID giver) {
        if (active(player, q.id())) return true;
        if (!available(player, q)) return false;
        begin(player, q, giver);
        return true;
    }

    /** Taken without asking whether it may be: for the maker's tests. */
    public static void begin(ServerPlayer player, Quest q, @Nullable UUID giver) {
        if (QuestSettings.get().rules().closes()) {
            for (String other : QuestIndex.get().closedBy(q.id())) if (active(player, other)) fail(player, other, CLOSED);
        }
        PlayerQuests data = PlayerQuests.get(player.server);
        Progress old = data.of(player.getUUID(), q.id());
        int times = old == null ? 0 : old.times;
        data.forget(player.getUUID(), q.id());
        Progress p = data.orNew(player.getUUID(), q.id());
        p.times = times;
        p.giver = giver != null ? giver : q.startRef() == null ? null
                : QuestPlaces.nearest(player, QuestPlaces.speakers(player.server, q.startRef().graph())).orElse(null);
        flags(player).set(q.id(), String.valueOf(QuestNode.FIRST_STEP));
        look(player, q, 0);
        QuestEvents.fire(player, q.id(), QuestEvents.What.TAKEN, String.valueOf(QuestNode.FIRST_STEP));
        QuestFeed.refresh(player);
    }

    /** A quest_step node was reached. */
    public static void step(ServerPlayer player, QuestStepNode node) {
        Quest q = QuestIndex.get().quest(node.quest());
        int at = flagStep(player, node.quest());
        if (q == null || !QuestSettings.get().quests() || at == 0 || at == node.step() || at > node.step() && !node.back()) return;
        setStep(player, q, node.step());
    }

    /** Put a quest under way at a step, whichever it was at; one without such a step is left alone. */
    public static boolean setStep(ServerPlayer player, Quest q, int step) {
        if (q.step(step) == null) return false;
        if (!active(player, q.id())) begin(player, q, null);
        flags(player).set(q.id(), String.valueOf(step));
        look(player, q, 0);
        QuestEvents.fire(player, q.id(), QuestEvents.What.STEP, String.valueOf(step));
        QuestFeed.refresh(player);
        return true;
    }

    public enum Finish {
        /** Completed here and now. */
        DONE,
        /** The player has it, and it is not done yet. */
        NOT_READY,
        /** The player doesn't have it. */
        NOT_TAKEN
    }

    /** A quest_end node was reached. */
    public static Finish finish(ServerPlayer player, QuestEndNode node) {
        Quest q = QuestIndex.get().quest(node.quest());
        if (q == null || !QuestSettings.get().quests() || !active(player, q.id())) return Finish.NOT_TAKEN;
        if (node.ending().takeItems()) deliver(player, q.id());
        look(player, q, 0);
        Step step = q.step(flagStep(player, q.id()));
        Progress p = progress(player, q.id());
        if (node.ending().needsReady()) {
            int from = node.ending().fromStep().orElse(q.lastStep());
            if (step == null || p == null || step.advances() || step.number() < from || !fulfilled(p, step)) return Finish.NOT_READY;
        }
        if (node.ending().takeItems() && step != null && p != null) {
            for (int i = 0; i < p.met.length && i < step.stage().objectives().size(); i++) {
                QuestObjective o = step.stage().objectives().get(i);
                if (p.met[i] && !o.handIn() && o.condition() instanceof ItemCondition c) QuestItems.take(player, c, c.count());
            }
        }
        complete(player, q, node);
        return Finish.DONE;
    }

    /** Complete it with this ending, ready or not. The rewards are the dialog's to give. */
    public static void complete(ServerPlayer player, Quest q, QuestEndNode node) {
        Progress p = PlayerQuests.get(player.server).orNew(player.getUUID(), q.id());
        p.step = 0;
        p.outcome = node.outcome();
        p.failure = null;
        p.endedAt = System.currentTimeMillis();
        p.times++;
        PlayerQuests.get(player.server).setDirty();
        flags(player).set(q.id(), QuestNode.COMPLETED);
        if (!node.ending().reputation().isEmpty()) Reputations.add(player, node.ending().reputation(), true);
        QuestFeed.notice(player, q, true, node.ending().text());
        QuestEvents.fire(player, q.id(), QuestEvents.What.COMPLETED, node.outcome());
        QuestFeed.refresh(player);
    }

    /** A quest_fail node was reached. */
    public static void fail(ServerPlayer player, QuestFailNode node) {
        if (fail(player, node.quest(), node.id()) && !node.reputation().isEmpty()) Reputations.add(player, node.reputation(), true);
    }

    public static boolean fail(ServerPlayer player, String quest) { return fail(player, quest, TOLD); }

    /** False when it was not under way. */
    static boolean fail(ServerPlayer player, String quest, String why) {
        if (!active(player, quest)) return false;
        Quest q = QuestIndex.get().quest(quest);
        PlayerQuests data = PlayerQuests.get(player.server);
        Progress p = data.orNew(player.getUUID(), quest);
        UUID giver = p.giver;
        p.step = 0;
        p.failure = why;
        p.endedAt = System.currentTimeMillis();
        data.setDirty();
        flags(player).set(quest, QuestNode.FAILED);
        if (q != null) QuestFeed.notice(player, q, false, QuestFeed.failure(player, q, p));
        QuestEvents.fire(player, quest, QuestEvents.What.FAILED, why);
        QuestFeed.refresh(player);
        // What a dialog says of it by itself has nothing to add; a clock that ran out does.
        if (q != null && q.startRef() != null && (why.equals(TIME) || why.equals(DEATH) || why.equals(CLOSED))) {
            DialogSessions.background(player, giver, q.startRef(), QuestStartNode.FAILED_PORT, quest + "@" + QuestNode.FAILED);
        }
        return true;
    }

    /** As if the player had never heard of it. */
    public static void forget(ServerPlayer player, String quest) {
        flags(player).clear(quest);
        PlayerQuests.get(player.server).forget(player.getUUID(), quest);
        QuestFeed.refresh(player);
    }

    /** Takes what the player has of what the step's {@code hand_in} objectives still want; returns how many items it was. */
    public static int deliver(ServerPlayer player, String quest) {
        Quest q = QuestIndex.get().quest(quest);
        if (q == null || !QuestSettings.get().quests() || !active(player, quest)) return 0;
        look(player, q, 0);
        Step step = q.step(flagStep(player, quest));
        Progress p = progress(player, quest);
        if (step == null || p == null) return 0;
        int given = 0;
        for (int i = 0; i < p.counts.length; i++) {
            QuestObjective o = step.stage().objectives().get(i);
            if (!o.handIn() || !(o.condition() instanceof ItemCondition c) || !step.stage().open(i, p.met)) continue;
            int n = QuestItems.take(player, c, (int) Math.max(0, c.count() - p.counts[i]));
            p.counts[i] += n;
            given += n;
        }
        if (given > 0) {
            PlayerQuests.get(player.server).setDirty();
            look(player, q, 0);
            QuestFeed.refresh(player);
        }
        return given;
    }

    // ---------------------------------------------------------------- objectives

    /** Tells one kind of happening to the quests' own counters. */
    @FunctionalInterface
    private interface Happening { long count(QuestCounter counter, long count); }

    private static void happened(ServerPlayer player, Happening what) {
        if (!QuestSettings.get().quests()) return;
        for (Quest q : QuestIndex.get().quests().values()) {
            Step step = q.step(flagStep(player, q.id()));
            Progress p = step == null ? null : progress(player, q.id());
            if (p == null || p.step != step.number() || p.counts.length != step.stage().objectives().size()) continue;
            boolean changed = false;
            for (int i = 0; i < p.counts.length; i++) {
                if (p.met[i] || !step.stage().open(i, p.met) || !(step.stage().objectives().get(i).condition() instanceof QuestCounter c)) continue;
                long n = what.count(c, p.counts[i]);
                changed |= n != p.counts[i];
                p.counts[i] = n;
            }
            if (changed) {
                PlayerQuests.get(player.server).setDirty();
                look(player, q, 0);
                QuestFeed.refresh(player);
            }
        }
    }

    public static void event(ServerPlayer player, String event, int times) {
        happened(player, (c, n) -> c.event(event, times, n));
    }

    /** Loader glue: something died. */
    public static void onDeath(LivingEntity victim, DamageSource source) {
        if (victim.level().isClientSide) return;
        Entity by = source.getEntity() instanceof ServerPlayer ? source.getEntity() : victim.getKillCredit();
        if (by instanceof ServerPlayer killer && killer != victim) {
            int share = QuestSettings.get().shareKills();
            for (ServerPlayer p : killer.serverLevel().players()) {
                if (p == killer || share > 0 && !p.isSpectator() && p.distanceToSqr(killer) <= (double) share * share) {
                    happened(p, (c, n) -> c.killed(p, victim, source, n));
                }
            }
        }
        if (victim instanceof ServerPlayer player) {
            happened(player, (c, n) -> c.died(n));
            if (QuestSettings.get().rules().failOnDeath()) {
                for (Quest q : QuestIndex.get().quests().values()) if (q.rules().failOnDeath()) fail(player, q.id(), DEATH);
            }
        }
    }

    /**
     * See how one quest of the player stands: bring the record in line with the flag, count, and go on when the step is done.
     * Returns whether anything a player could notice changed.
     */
    private static boolean look(ServerPlayer player, Quest q, int ticks) {
        int at = flagStep(player, q.id());
        PlayerQuests data = PlayerQuests.get(player.server);
        Progress p = data.of(player.getUUID(), q.id());
        if (at == 0) {
            if (p == null || !p.active()) return false;
            p.step = 0; // the flag was cleared or ended from outside
            if (p.endedAt == 0) p.endedAt = System.currentTimeMillis();
            data.setDirty();
            return true;
        }
        Step step = q.step(at);
        if (p == null) p = data.orNew(player.getUUID(), q.id());
        int n = step == null ? 0 : step.stage().objectives().size();
        boolean changed = false;
        if (p.step != at) {
            p.arm(at, n);
            changed = true;
        } else if (p.counts.length != n || p.seen.length != n || p.met.length != n) {
            p.size(n, false);
        }
        if (ticks > 0) p.played += ticks;
        if (step != null) changed |= count(player, step, p, ticks);
        if (changed || ticks > 0) data.setDirty();
        int limit = QuestSettings.get().rules().timeLimits() ? q.rules().timeLimit() : 0;
        if (step != null && !p.moved && step.advances() && fulfilled(p, step)) {
            p.moved = true;
            DialogSessions.background(player, p.giver, step.ref(), QuestNode.ADVANCED, q.id() + "@" + at);
            return true;
        }
        if (limit > 0 && p.played >= limit * 20L) {
            fail(player, q.id(), TIME);
            return true;
        }
        return changed;
    }

    private static boolean count(ServerPlayer player, Step step, Progress p, int ticks) {
        DialogContext ctx = context(player);
        boolean changed = false;
        for (int i = 0; i < p.counts.length; i++) {
            QuestObjective o = step.stage().objectives().get(i);
            Condition c = o.condition();
            // Things in the pocket can leave it again, and a flag can be taken back; everything else, once done, is done.
            boolean lasting = c instanceof ItemCondition item ? o.handIn() && p.counts[i] >= item.count() : !(c instanceof FlagCondition);
            if (p.met[i] && lasting || !step.stage().open(i, p.met)) continue;
            long before = p.counts[i];
            boolean met;
            try {
                switch (c) {
                    case QuestCounter q -> {
                        if (ticks > 0) p.counts[i] = q.tick(player, p.counts[i], ticks);
                        met = p.counts[i] >= q.goal();
                    }
                    case ItemCondition item -> {
                        if (!o.handIn()) p.counts[i] = Math.min(item.count(), QuestItems.count(player, item));
                        met = p.counts[i] + carried(player, step, o) >= item.count();
                    }
                    case CountingCondition counting -> {
                        long now = counting.count(ctx);
                        // Only growth counts, and only from here on; a total that shrank was reset, by a restart or a command.
                        if (p.seen[i] != PlayerQuests.UNSEEN && now > p.seen[i]) p.counts[i] += now - p.seen[i];
                        p.seen[i] = now;
                        met = p.counts[i] >= counting.amount();
                    }
                    default -> {
                        met = c.test(ctx);
                        p.counts[i] = met ? 1 : 0;
                    }
                }
            } catch (RuntimeException e) {
                NpcsLd.LOGGER.error("Quest step {}: objective {} failed for {}", step.ref(), i + 1, player.getGameProfile().getName(), e);
                continue;
            }
            if (met && !p.met[i]) o.id().ifPresent(p.did::add);
            changed |= p.counts[i] / unit(c) != before / unit(c) || met != p.met[i];
            p.met[i] = met;
        }
        return changed;
    }

    /**
     * What the player still carries of a {@code hand_in} objective. It is as good as given where the quest is about to be
     * handed in, since that takes it; a step that goes on by itself waits until it really was given.
     */
    static int carried(ServerPlayer player, Step step, QuestObjective o) {
        return o.handIn() && !step.advances() && o.condition() instanceof ItemCondition item ? QuestItems.count(player, item) : 0;
    }

    static int unit(Condition c) { return c instanceof QuestCounter q ? Math.max(1, q.unit()) : 1; }

    /** How much of an objective is enough, in the same measure as its count. */
    static long goal(QuestObjective o) {
        return switch (o.condition()) {
            case QuestCounter q -> q.goal();
            case ItemCondition i -> i.count();
            case CountingCondition c -> c.amount();
            default -> 1;
        };
    }

    // ---------------------------------------------------------------- the server's rhythm

    private static long refreshAll = Long.MIN_VALUE / 2;

    /** The quests or the rules changed: everybody's journal anew within the next moments, a few players each tick. */
    static void refreshAll(MinecraftServer server) { refreshAll = server.getTickCount(); }

    public static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        for (ServerPlayer player : java.util.List.copyOf(server.getPlayerList().getPlayers())) {
            long turn = now + (player.getUUID().hashCode() & 0xFF); // not everybody in the same tick
            if (turn % LOOK != 0) continue;
            boolean changed = false;
            if (QuestSettings.get().quests()) {
                for (Quest q : QuestIndex.get().quests().values()) changed |= look(player, q, LOOK);
            }
            if (changed || turn % REFRESH == 0 || Math.abs(now - refreshAll) <= LOOK) QuestFeed.refresh(player);
        }
    }

    /** What was counted since the last look would be lost with the running totals. */
    public static void onDisconnect(ServerPlayer player) {
        if (!QuestSettings.get().quests()) return;
        for (Quest q : QuestIndex.get().quests().values()) {
            Progress p = progress(player, q.id());
            Step step = p == null ? null : q.step(p.step);
            if (step == null || p.counts.length != step.stage().objectives().size() || p.seen.length != p.counts.length) continue;
            if (count(player, step, p, 0)) PlayerQuests.get(player.server).setDirty();
            java.util.Arrays.fill(p.seen, PlayerQuests.UNSEEN);
        }
    }

    public static void onJoin(ServerPlayer player) { QuestFeed.refresh(player); }

    /** The name of the ending the quest was completed with, last time. */
    public static Optional<String> outcome(ServerPlayer player, String quest) {
        Progress p = progress(player, quest);
        return p == null || !completed(player, quest) ? Optional.empty() : p.outcome();
    }
}
