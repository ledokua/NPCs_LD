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
import net.ledok.npcsld.dialog.condition.WaitOnlyCondition;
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

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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

    /** What a quest's own conditions are asked in: nobody is talking, but "the NPC's reputation" is that of whoever gives it. */
    private static DialogContext context(ServerPlayer player, Quest q, @Nullable UUID giver) {
        return new AmbientContext(player, null, () -> QuestPlaces.reputation(player.server, q, giver));
    }

    /** The step the flag says, 0 when the quest is not under way. A flag that is no number was not set by a quest. */
    private static int flagStep(ServerPlayer player, String quest) {
        String v = flags(player).get(quest).orElse("").trim();
        if (v.isEmpty() || !Character.isDigit(v.charAt(0))) return 0; // most quests, most of the time
        try {
            double n = Double.parseDouble(v);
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

    /** Completed at some time, whatever became of it since: one that can be repeated doesn't take back what it opened or closed. */
    public static boolean completedOnce(ServerPlayer player, String quest) {
        if (completed(player, quest)) return true;
        Progress p = progress(player, quest);
        return p != null && p.times > 0;
    }

    public static int step(ServerPlayer player, String quest) { return flagStep(player, quest); }

    public static @Nullable Progress progress(ServerPlayer player, String quest) {
        return PlayerQuests.get(player.server).of(player.getUUID(), quest);
    }

    /** The quests whose objectives are being counted just now. */
    private static final Set<String> COUNTING = new HashSet<>();
    /** The quests whose {@code requires} are being asked just now. */
    private static final Set<String> ASKING = new HashSet<>();

    /** What was logged already. It is asked every second, for every player. */
    private static final Set<String> TOLD_OF = new HashSet<>();

    /** Which quests under way would fail if the player took this one now. */
    static List<Quest> givingWay(ServerPlayer player, Quest q) {
        if (!QuestSettings.get().rules().closes() || active(player, q.id())) return List.of();
        return QuestIndex.get().closedBy(q.id()).stream().filter(other -> active(player, other)).sorted()
                .map(QuestIndex.get()::quest).filter(java.util.Objects::nonNull).toList();
    }

    /** Whether the player could take it this moment. */
    public static boolean available(ServerPlayer player, Quest q) { return available(player, q, null); }

    /** @param giver the NPC it would be from; null for whichever has it */
    private static boolean available(ServerPlayer player, Quest q, @Nullable UUID giver) {
        if (!QuestSettings.get().quests() || q.start() == null || active(player, q.id())) return false;
        QuestStartNode.Rules rules = q.rules();
        Progress p = progress(player, q.id());
        long since = p == null ? Long.MAX_VALUE : System.currentTimeMillis() - p.endedAt;
        if (completed(player, q.id())) {
            if (rules.repeatAfter() < 0 || !QuestSettings.get().rules().repeats() || since < rules.repeatAfter() * 1000L) return false;
        } else if (failed(player, q.id())) {
            if (rules.retryAfter() < 0 || since < rules.retryAfter() * 1000L) return false;
        }
        for (String before : rules.after()) if (!completedOnce(player, before)) return false;
        if (QuestSettings.get().rules().closes()) {
            // One under way gives way to this one. The way back is shut, though, as long as the other side is held:
            // else one could go to and fro, and take what each start gives every time.
            boolean gaveWay = p != null && CLOSED.equals(p.failure) && failed(player, q.id());
            for (String other : QuestIndex.get().closedBy(q.id())) if (completedOnce(player, other) || gaveWay && active(player, other)) return false;
        }
        if (rules.requires().isEmpty()) return true;
        if (!ASKING.add(q.id())) return false; // it waits for itself, by way of other quests: the checks name it
        try {
            DialogContext ctx = context(player, q, giver);
            for (Condition c : rules.requires()) if (!c.test(ctx)) return false;
            return true;
        } catch (RuntimeException | LinkageError e) {
            if (TOLD_OF.add("requires of " + q.id())) NpcsLd.LOGGER.error("What quest {} requires can't be asked; nobody can take it", q.id(), e);
            return false;
        } finally {
            ASKING.remove(q.id());
        }
    }

    /**
     * Whether it can be handed in somewhere: the step is done, an ending is in reach, and what follows by itself, if
     * anything, has been followed and left the quest where it is.
     */
    public static boolean ready(ServerPlayer player, Quest q) {
        Progress p = progress(player, q.id());
        Step step = q.step(flagStep(player, q.id()));
        return p != null && step != null && (!step.advances() || p.moved) && fulfilled(p, step)
                && q.ends().stream().anyMatch(e -> e.from() <= step.number());
    }

    static boolean fulfilled(Progress p, Step step) {
        return step.whole() && p.met.length == step.stage().objectives().size() && step.stage().fulfilled(p.met);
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
                if (COUNTING.contains(q.id())) yield false; // one of its own objectives waits for this, maybe by way of other quests: the checks name it
                sync(player, q, 0); // what was picked up a moment ago counts in this very conversation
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
        if (!available(player, q, giver)) return false;
        begin(player, q, giver);
        return true;
    }

    /** Taken without asking whether it may be: for the maker's tests. */
    public static void begin(ServerPlayer player, Quest q, @Nullable UUID giver) {
        put(player, q, giver);
        look(player, q, 0);
        QuestFeed.refresh(player);
    }

    /** Into its first step, and no further yet: whoever listens hears of the taking before anything that comes of it. */
    private static void put(ServerPlayer player, Quest q, @Nullable UUID giver) {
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
        sync(player, q, 0);
        QuestEvents.fire(player, q.id(), QuestEvents.What.TAKEN, String.valueOf(QuestNode.FIRST_STEP));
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
        if (!active(player, q.id())) put(player, q, null);
        flags(player).set(q.id(), String.valueOf(step));
        sync(player, q, 0);
        QuestEvents.fire(player, q.id(), QuestEvents.What.STEP, String.valueOf(step));
        look(player, q, 0);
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
        // Only counted, never sent on its way: this is the way.
        sync(player, q, 0);
        Step step = q.step(flagStep(player, q.id()));
        Progress p = progress(player, q.id());
        // Nothing is taken for an ending that is out of reach.
        if (step != null && !step.whole()) return Finish.NOT_READY;
        boolean needsReady = node.ending().needsReady();
        if (needsReady && (step == null || p == null || step.number() < node.ending().fromStep().orElse(q.lastStep()))) return Finish.NOT_READY;
        if (node.ending().takeItems() && step != null && p != null && give(player, step, p, true) > 0) sync(player, q, 0);
        if (needsReady && !fulfilled(p, step)) return Finish.NOT_READY;
        if (node.ending().takeItems() && step != null && p != null) {
            for (int i : step.stage().paid(p.met, p.counts)) {
                QuestObjective o = step.stage().objectives().get(i);
                if (!o.handIn() && o.condition() instanceof ItemCondition c) QuestItems.take(player, c, c.count());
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
        boolean known = flags(player).get(quest).isPresent() || progress(player, quest) != null;
        flags(player).clear(quest);
        PlayerQuests.get(player.server).forget(player.getUUID(), quest);
        if (known) QuestEvents.fire(player, quest, QuestEvents.What.FORGOTTEN, "");
        QuestFeed.refresh(player);
    }

    /** Takes what the player has of what the step's {@code hand_in} objectives still want; returns how many items it was. */
    public static int deliver(ServerPlayer player, String quest) {
        Quest q = QuestIndex.get().quest(quest);
        if (q == null || !QuestSettings.get().quests() || !active(player, quest)) return 0;
        sync(player, q, 0);
        Step step = q.step(flagStep(player, quest));
        Progress p = progress(player, quest);
        int given = step == null || p == null || !step.whole() ? 0 : give(player, step, p, false);
        if (given > 0) {
            look(player, q, 0);
            QuestFeed.refresh(player);
        }
        return given;
    }

    /** @param last there is no later chance to bring the rest, so what is optional is taken only when it is enough */
    private static int give(ServerPlayer player, Step step, Progress p, boolean last) {
        QuestStage stage = step.stage();
        int only = stage.mode() == QuestStage.Mode.ANY ? stage.whichToGive(p.met, p.counts, c -> QuestItems.count(player, c)) : -1;
        int given = 0;
        for (int i = 0; i < p.counts.length; i++) {
            QuestObjective o = stage.objectives().get(i);
            if (!o.handIn() || !(o.condition() instanceof ItemCondition c) || !stage.open(i, p.met)) continue;
            if (stage.mode() == QuestStage.Mode.ANY && !o.optional() && i != only) continue; // one is enough, so one is taken
            int rest = (int) Math.max(0, c.count() - p.counts[i]);
            if (last && o.optional() && QuestItems.count(player, c) < rest) continue;
            int n = QuestItems.take(player, c, rest);
            p.counts[i] += n;
            given += n;
        }
        if (given > 0) PlayerQuests.get(player.server).setDirty();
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
            if (p == null || !step.whole() || p.step != step.number()) continue;
            boolean changed = p.fit(step.asks()); // the dialog may have been saved a moment ago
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
        if (by instanceof ServerPlayer killer && killer != victim && net.ledok.npcsld.util.RealPlayers.is(killer)) {
            int share = QuestSettings.get().shareKills();
            // All of them first: what a kill sets off may take a player, or the killer, out of this world.
            List<ServerPlayer> there = killer.serverLevel().players().stream().filter(p -> p == killer
                    || share > 0 && !p.isSpectator() && p.distanceToSqr(killer) <= (double) share * share).toList();
            for (ServerPlayer p : there) happened(p, (c, n) -> c.killed(p, victim, source, n));
        }
        if (victim instanceof ServerPlayer player) {
            happened(player, (c, n) -> c.died(n));
            if (QuestSettings.get().rules().failOnDeath()) {
                for (Quest q : QuestIndex.get().quests().values()) if (q.rules().failOnDeath()) fail(player, q.id(), DEATH);
            }
        }
    }

    /** Bring the record in line with the flag, and count. Nothing comes of it yet, so it may be asked for at any moment. */
    private static boolean sync(ServerPlayer player, Quest q, int ticks) {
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
        if (ticks > 0) p.played += ticks;
        boolean changed = false;
        if (step != null && step.whole()) {
            if (p.step != at) {
                p.arm(at, step.asks());
                changed = true;
            } else {
                changed = p.fit(step.asks());
            }
            changed |= count(player, q, step, p, ticks);
        } // else its file is broken or missing just now, and what was done of it must be there when it is back
        if (changed || ticks > 0) data.setDirty();
        return changed;
    }

    /** So many steps with nothing to do in them, one out of the other, are a circle. */
    private static final int MAX_AT_ONCE = 64;
    private static int atOnce;

    /**
     * See how one quest of the player stands, and go on when the step is done or fail it when its time is over. Returns
     * whether anything a player could notice changed.
     */
    private static boolean look(ServerPlayer player, Quest q, int ticks) {
        boolean changed = sync(player, q, ticks);
        int at = flagStep(player, q.id());
        Progress p = at == 0 ? null : progress(player, q.id());
        if (p == null) return changed;
        Step step = q.step(at);
        if (step == null && p.step == at && q.start() != null && !QuestIndex.outOfReach(q.id(), at)) { // it was there once: its maker took it out
            Integer before = q.steps().lowerKey(at);
            if (before != null) {
                NpcsLd.LOGGER.warn("Quest {} has no step {} any more; {} goes on from step {}", q.id(), at, player.getGameProfile().getName(), before);
                return setStep(player, q, before);
            }
        }
        int limit = QuestSettings.get().rules().timeLimits() ? q.rules().timeLimit() : 0;
        if (step != null && !p.moved && step.advances() && fulfilled(p, step)) {
            p.moved = true;
            PlayerQuests.get(player.server).setDirty();
            if (atOnce >= MAX_AT_ONCE) {
                NpcsLd.LOGGER.error("Quest {} goes round in a circle with nothing to do in it; {} stays at {}", q.id(), player.getGameProfile().getName(), step.ref());
                return true;
            }
            atOnce++;
            try {
                DialogSessions.background(player, p.giver, step.ref(), QuestNode.ADVANCED, q.id() + "@" + at);
            } finally {
                atOnce--;
            }
            return true;
        }
        if (limit > 0 && p.played >= limit * 20L) {
            fail(player, q.id(), TIME);
            return true;
        }
        return changed;
    }

    /**
     * The walk a finished step sent the player on is gone before it came to its end: the dialog changed under it, or an
     * operator cleared it away. It is walked again, or the quest would stand still for good.
     *
     * @param errand {@code <quest>@<step>}
     */
    public static void walkLost(ServerPlayer player, String errand) {
        String quest = errand.substring(0, errand.lastIndexOf('@'));
        Progress p = progress(player, quest);
        if (p == null || !p.moved || !errand.equals(quest + "@" + flagStep(player, quest))) return;
        p.moved = false;
        PlayerQuests.get(player.server).setDirty();
    }

    private static boolean count(ServerPlayer player, Quest quest, Step step, Progress p, int ticks) {
        if (!COUNTING.add(quest.id())) return false;
        try {
            return countAll(player, quest, step, p, ticks);
        } finally {
            COUNTING.remove(quest.id());
        }
    }

    private static boolean countAll(ServerPlayer player, Quest quest, Step step, Progress p, int ticks) {
        DialogContext ctx = context(player, quest, p.giver);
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
                        // Only growth counts, only from here on, and only past the most there ever was: a total that can
                        // fall, like the spells one carries, would otherwise be taken off and put on again.
                        if (p.seen[i] != PlayerQuests.UNSEEN && now > p.seen[i]) p.counts[i] += now - p.seen[i];
                        p.seen[i] = Math.max(p.seen[i], now);
                        met = p.counts[i] >= counting.amount();
                    }
                    default -> {
                        met = c.test(ctx);
                        p.counts[i] = met ? 1 : 0;
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                if (TOLD_OF.add(step.ref() + " " + i)) NpcsLd.LOGGER.error("Quest step {}: objective {} failed for {}", step.ref(), i + 1, player.getGameProfile().getName(), e);
                continue;
            }
            if (met != p.met[i]) o.id().ifPresent(id -> { if (met) p.did.add(id); else p.did.remove(id); });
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
        if (now % 200 == 0) Placements.get(server).forgetLost(server);
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            long turn = now + (player.getUUID().hashCode() & 0xFF); // not everybody in the same tick
            if (turn % LOOK != 0) continue;
            boolean changed = false;
            if (QuestSettings.get().quests()) {
                for (Quest q : QuestIndex.get().quests().values()) changed |= look(player, q, LOOK);
            }
            if (changed || turn % REFRESH == 0 || Math.abs(now - refreshAll) <= LOOK) QuestFeed.refresh(player);
        }
    }

    /** What was counted since the last look would be lost with the totals that are kept in memory only. */
    public static void onDisconnect(ServerPlayer player) {
        if (!QuestSettings.get().quests()) return;
        for (Quest q : QuestIndex.get().quests().values()) {
            Progress p = progress(player, q.id());
            Step step = p == null ? null : q.step(p.step);
            if (step == null || !step.whole() || p.counts.length != step.stage().objectives().size() || p.seen.length != p.counts.length) continue;
            if (count(player, q, step, p, 0)) PlayerQuests.get(player.server).setDirty();
        }
    }

    public static void onJoin(ServerPlayer player) {
        // Totals kept in memory begin at nothing after a restart, so what was seen of them means nothing any more.
        for (Quest q : QuestIndex.get().quests().values()) {
            Progress p = progress(player, q.id());
            if (p == null) continue;
            Step step = q.step(p.step);
            if (step == null || !step.whole()) { // which of them was such a total can't be told until the file is back
                java.util.Arrays.fill(p.seen, PlayerQuests.UNSEEN);
                continue;
            }
            p.fit(step.asks()); // the dialog may have been edited meanwhile
            for (int i = 0; i < p.seen.length && i < step.stage().objectives().size(); i++) {
                if (step.stage().objectives().get(i).condition() instanceof WaitOnlyCondition) p.seen[i] = PlayerQuests.UNSEEN;
            }
        }
        QuestFeed.refresh(player);
    }

    /** The name of the ending the quest was completed with, last time. */
    public static Optional<String> outcome(ServerPlayer player, String quest) {
        Progress p = progress(player, quest);
        return p == null || !completed(player, quest) ? Optional.empty() : p.outcome();
    }
}
