package net.ledok.npcsld.quest;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.condition.HoldCondition;
import net.ledok.npcsld.dialog.condition.KillCondition;
import net.ledok.npcsld.dialog.condition.NearCondition;
import net.ledok.npcsld.dialog.condition.StashCondition;
import net.ledok.npcsld.dialog.node.QuestStartNode;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.JournalPayloads;
import net.ledok.npcsld.quest.PlayerQuests.Progress;
import net.ledok.npcsld.quest.QuestIndex.End;
import net.ledok.npcsld.quest.QuestIndex.Quest;
import net.ledok.npcsld.quest.QuestIndex.Step;
import net.ledok.npcsld.reputation.Reputation;
import net.ledok.npcsld.reputation.ReputationManager;
import net.ledok.npcsld.reputation.Reputations;
import net.ledok.npcsld.util.Placeholders;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Turns the quests made in dialogs into what their player's journal shows. Knows the rules of telling, changes nothing. */
public final class QuestFeed {
    private QuestFeed() {}

    private static final ResourceLocation SOURCE = NpcsLd.id("quests");

    static void refresh(ServerPlayer player) {
        List<JournalEntry> out = new ArrayList<>();
        QuestSettings settings = QuestSettings.get();
        boolean on = settings.quests() && settings.shown().journal() && !QuestIndex.get().quests().isEmpty();
        if (!on && !QuestJournal.has(player, SOURCE)) return;
        if (on) {
            Map<String, JournalEntry.Builder> known = new LinkedHashMap<>();
            for (Quest q : QuestIndex.get().quests().values()) {
                JournalEntry.Builder e = entry(player, q, settings.shown());
                if (e != null) known.put(q.id(), e);
            }
            if (settings.shown().map() != QuestSettings.Ahead.OFF) map(player, known, settings.shown().map());
            known.values().forEach(b -> out.add(b.build()));
        }
        QuestJournal.set(player, SOURCE, out);
    }

    /** Adds what is ahead, and to every quest those shown that it comes after. */
    private static void map(ServerPlayer player, Map<String, JournalEntry.Builder> known, QuestSettings.Ahead ahead) {
        Set<String> reached = Set.copyOf(known.keySet()), veiled = new java.util.HashSet<>();
        for (Quest q : QuestIndex.get().quests().values()) {
            if (q.start() == null || reached.contains(q.id())) continue;
            QuestStartNode.Ahead own = q.start().about().ahead();
            boolean open = own == QuestStartNode.Ahead.OPEN || own == QuestStartNode.Ahead.USUAL && ahead == QuestSettings.Ahead.ALL;
            boolean next = own == QuestStartNode.Ahead.USUAL && ahead == QuestSettings.Ahead.NEXT && q.rules().after().stream().anyMatch(reached::contains);
            if (open) known.put(q.id(), builder(player, q, JournalEntry.Status.LOCKED).mapOnly());
            else if (next) {
                veiled.add(q.id());
                known.put(q.id(), JournalEntry.of(id(q.id()), UNKNOWN, Component.literal("???"), JournalEntry.Status.LOCKED).mapOnly());
            }
        }
        known.forEach((id, b) -> b.after(QuestIndex.get().quest(id).rules().after().stream().filter(known::containsKey).map(QuestFeed::id).toList()));
        Map<String, Component> names = branches(player.server);
        known.forEach((id, b) -> { if (!veiled.contains(id)) b.branch(names.getOrDefault(id, Component.empty())); });
    }

    private static Map<String, Component> branches = Map.of();
    private static @Nullable QuestIndex branchesOf;
    private static int branchesAt;

    /** Quest → its branch's name. Looked up for everybody together now and then: NPCs seldom come, go or change their names. */
    public static Map<String, Component> branches(net.minecraft.server.MinecraftServer server) {
        QuestIndex index = QuestIndex.get();
        if (branchesOf == index && Math.abs(server.getTickCount() - branchesAt) < 100) return branches;
        Map<String, Component> out = new HashMap<>();
        for (Quest q : index.quests().values()) if (q.start() != null) out.put(q.id(), branch(server, q));
        branches = out;
        branchesOf = index;
        branchesAt = server.getTickCount();
        return out;
    }

    private static Component branch(net.minecraft.server.MinecraftServer server, Quest q) {
        String own = q.start().about().branch().trim();
        if (!own.isEmpty()) return Component.translatableWithFallback("npcs_ld.quest_branch." + own, own);
        // Of several NPCs always the same one, so that a quest doesn't move about on the map.
        return QuestPlaces.speakers(server, q.startRef().graph()).stream().min(UUID::compareTo).map(n -> Placements.get(server).of(n))
                .map(Placements.Placement::name)
                // Taken from nobody the server has seen: it goes with the quest before it, and a first one by its category.
                .orElseGet(() -> q.rules().after().stream().anyMatch(a -> QuestIndex.get().quest(a) != null) ? Component.empty() : category(q.start().about()).title());
    }

    private static final JournalEntry.Category UNKNOWN = new JournalEntry.Category("npcs_ld:unknown", Component.empty(), ItemStack.EMPTY);

    private static ResourceLocation id(String quest) { return NpcsLd.id("quest/" + quest); }

    /** Null for a quest there is nothing to say about yet. */
    private static JournalEntry.@Nullable Builder entry(ServerPlayer player, Quest q, QuestSettings.Shown shown) {
        QuestStartNode start = q.start();
        if (start == null) return null;
        JournalEntry.Builder b;
        if (QuestEngine.active(player, q.id())) {
            Progress p = QuestEngine.progress(player, q.id());
            Step step = q.step(QuestEngine.step(player, q.id()));
            if (p == null || step == null) return null;
            boolean ready = QuestEngine.ready(player, q);
            b = builder(player, q, ready ? JournalEntry.Status.READY : JournalEntry.Status.ACTIVE);
            b.description(say(player, words(q, step.number())));
            active(player, q, p, step, ready, b, shown);
        } else if (shown.available() && QuestEngine.available(player, q)) {
            UUID giver = QuestPlaces.nearest(player, QuestPlaces.speakers(player.server, q.startRef().graph())).orElse(null);
            if (giver == null) return null; // nobody to go to: a quest that comes by itself is a surprise until it does
            b = builder(player, q, JournalEntry.Status.AVAILABLE).giver(name(player, giver), QuestPlaces.npc(player.server, giver));
        } else if (QuestEngine.completed(player, q.id())) {
            Progress p = QuestEngine.progress(player, q.id());
            End end = p == null ? null : p.outcome().map(q::ending).orElse(null);
            b = builder(player, q, JournalEntry.Status.COMPLETED);
            Component text = end == null ? Component.empty() : end.node().ending().text();
            b.description(say(player, text.getString().isBlank() ? words(q, q.lastStep()) : text));
            if (end != null) {
                recipientName(player, q, end).ifPresent(n -> b.giver(n, null));
                end.rewards().items().forEach(b::reward);
                end.rewards().notes().forEach(b::note);
            }
        } else if (shown.failed() && QuestEngine.failed(player, q.id())) {
            Progress p = QuestEngine.progress(player, q.id());
            b = builder(player, q, JournalEntry.Status.FAILED).description(failure(player, q, p));
        } else {
            return null;
        }
        return b;
    }

    private static JournalEntry.Builder builder(ServerPlayer player, Quest q, JournalEntry.Status status) {
        QuestStartNode.About about = q.start().about();
        Component title = about.title().getString().isBlank() ? Component.literal(q.id()) : say(player, about.title());
        return JournalEntry.of(id(q.id()), category(about), title, status);
    }

    private static JournalEntry.Category category(QuestStartNode.About about) {
        String c = about.category().isBlank() ? "side" : about.category();
        return new JournalEntry.Category("npcs_ld:" + c, Component.translatableWithFallback("npcs_ld.quest_category." + c,
                Character.toUpperCase(c.charAt(0)) + c.substring(1).replace('_', ' ')), icon(about));
    }

    static ItemStack icon(QuestStartNode.About about) {
        return about.icon().flatMap(BuiltInRegistries.ITEM::getOptional).map(ItemStack::new).orElseGet(() -> new ItemStack(
                about.category().equals("story") ? Items.WRITTEN_BOOK : about.category().equals("event") ? Items.CLOCK : Items.PAPER));
    }

    /** What the journal says in a step: its own words, or the last ones said before it. */
    private static Component words(Quest q, int step) {
        for (Step s : q.steps().headMap(step, true).descendingMap().values()) if (!s.stage().text().getString().isBlank()) return s.stage().text();
        return Component.empty();
    }

    private static void active(ServerPlayer player, Quest q, Progress p, Step step, boolean ready, JournalEntry.Builder b, QuestSettings.Shown shown) {
        QuestStage stage = step.stage();
        Optional<QuestTarget> target = Optional.empty();
        for (int i = 0; i < stage.objectives().size() && i < p.met.length; i++) {
            QuestObjective o = stage.objectives().get(i);
            if (o.hidden() && !p.met[i] || !stage.open(i, p.met)) continue;
            int unit = QuestEngine.unit(o.condition());
            int goal = (int) Math.max(1, (QuestEngine.goal(o) + unit - 1) / unit);
            int done = p.met[i] ? goal : (int) Math.min(goal - 1, p.counts[i] / unit + QuestEngine.carried(player, step, o)); // as many as asked, yet not done: not shown as done
            b.objective(say(player, QuestTexts.of(o)), done, goal, o.optional() ? Component.translatable("npcs_ld.quest.optional") : Component.empty());
            if (target.isEmpty() && !p.met[i] && !o.optional()) target = o.target().or(() -> at(o));
        }
        int limit = QuestSettings.get().rules().timeLimits() ? q.rules().timeLimit() : 0;
        if (limit > 0) b.endsAt(player.serverLevel().getGameTime() + Math.max(0, limit * 20L - p.played));

        boolean done = QuestEngine.fulfilled(p, step) && !step.advances();
        if (ready) {
            handIn(player, q, step, b, shown);
            return;
        }
        // Before the last step, being done means somebody has to hear of it.
        Optional<JournalEntry.Place> place = target.or(stage::target).flatMap(t -> QuestPlaces.place(player, t));
        Integer next = q.steps().higherKey(step.number());
        if (done && stage.target().isEmpty() && next != null) {
            UUID who = QuestPlaces.nearest(player, QuestPlaces.speakers(player.server, q.step(next).ref().graph())).orElse(p.giver);
            if (who != null) {
                b.objective(Component.translatable("npcs_ld.quest.talk_to", name(player, who)), 0, 1);
                b.giver(name(player, who), QuestPlaces.npc(player.server, who)).target(QuestPlaces.npc(player.server, who));
                return;
            }
        }
        if (p.giver != null && Placements.get(player.server).of(p.giver) != null) b.giver(name(player, p.giver), QuestPlaces.npc(player.server, p.giver));
        b.target(place.orElse(null));
        // A quest with one way out shows its reward all along.
        if (q.ends().size() == 1 && q.ends().get(0).node().ending().listed()) {
            q.ends().get(0).rewards().items().forEach(b::reward);
            q.ends().get(0).rewards().notes().forEach(b::note);
        } else if (shown.recipients()) {
            recipients(player, q, Integer.MAX_VALUE).forEach(b::recipient);
        }
    }

    static Optional<QuestTarget> at(QuestObjective o) {
        return switch (o.condition()) {
            case NearCondition n -> Optional.of(n.at());
            case HoldCondition h -> Optional.of(h.at());
            case StashCondition s -> Optional.of(s.at());
            case KillCondition k -> k.at();
            default -> Optional.empty();
        };
    }

    // ---------------------------------------------------------------- whom to hand it to

    private static void handIn(ServerPlayer player, Quest q, Step step, JournalEntry.Builder b, QuestSettings.Shown shown) {
        List<JournalEntry.Recipient> all = recipients(player, q, step.number());
        if (all.isEmpty()) return; // only secret ways out: the player has to find them
        List<UUID> npcs = new ArrayList<>();
        MutableComponent names = Component.empty();
        for (int i = 0; i < all.size(); i++) {
            if (!all.get(i).name().equals(NOBODY)) {
                if (!names.getSiblings().isEmpty()) names.append(" / ");
                names.append(all.get(i).name());
            }
            all.get(i).at().flatMap(JournalEntry.Place::npc).ifPresent(npcs::add);
        }
        JournalEntry.Place where = QuestPlaces.nearest(player, npcs).map(n -> QuestPlaces.npc(player.server, n))
                .or(() -> all.stream().flatMap(r -> r.at().stream()).findFirst()).orElse(null);
        b.giver(names, where).target(where);
        if (shown.recipients() && (all.size() > 1 || !all.get(0).effects().isEmpty())) {
            all.forEach(b::recipient);
        } else {
            all.get(0).rewards().forEach(b::reward);
            all.get(0).notes().forEach(b::note);
        }
    }

    private static List<JournalEntry.Recipient> recipients(ServerPlayer player, Quest q, int step) {
        List<JournalEntry.Recipient> out = new ArrayList<>();
        for (End e : q.ends()) {
            if (!e.node().ending().listed() || e.from() > step) continue;
            Optional<JournalEntry.Place> at = e.node().ending().recipient().map(t -> QuestPlaces.place(player, t))
                    .orElseGet(() -> QuestPlaces.nearest(player, QuestPlaces.speakers(player.server, e.ref().graph()))
                            .map(n -> QuestPlaces.npc(player.server, n)));
            out.add(new JournalEntry.Recipient(recipientName(player, q, e).orElse(NOBODY), at, effects(player, q, e), e.rewards().items(), e.rewards().notes()));
        }
        return out;
    }

    /** Stands for the name of a recipient that is no NPC the server knows. */
    private static final Component NOBODY = Component.literal("…");

    private static Optional<Component> recipientName(ServerPlayer player, Quest q, End e) {
        Optional<UUID> npc = e.node().ending().recipient().map(t -> QuestPlaces.nearest(player, QuestPlaces.npcs(player.server, t)))
                .orElseGet(() -> QuestPlaces.nearest(player, QuestPlaces.speakers(player.server, e.ref().graph())));
        return npc.map(n -> Placements.get(player.server).of(n)).map(Placements.Placement::name);
    }

    /** What the player may know of an ending's consequences, whoever gains first. */
    static List<JournalEntry.Effect> effects(ServerPlayer player, Quest q, End e) {
        QuestStartNode.Consequences told = QuestSettings.get().shown().consequences().orElse(q.rules().consequences());
        if (told == QuestStartNode.Consequences.NONE) return List.of();
        List<JournalEntry.Effect> out = new ArrayList<>();
        Map<ResourceLocation, Integer> changes = Reputations.spread(e.node().ending().reputation());
        changes.forEach((id, n) -> {
            Reputation r = ReputationManager.get().reputation(id);
            if (r == null || r.show() == Reputation.Show.NEVER) return;
            out.add(new JournalEntry.Effect(say(player, r.title()), n > 0,
                    told == QuestStartNode.Consequences.NUMBERS && r.numbers() ? n : 0));
        });
        out.sort(java.util.Comparator.comparing(JournalEntry.Effect::up).reversed());
        return out;
    }

    /** The consequences of answering so, for the end of the answer's own line; empty when there are none to tell. */
    public static Component optionHint(ServerPlayer player, net.ledok.npcsld.dialog.node.QuestEndNode node) {
        QuestSettings.Shown shown = QuestSettings.get().shown();
        Quest q = QuestIndex.get().quest(node.quest());
        if (!shown.optionHints() || q == null || !node.ending().listed() || !QuestEngine.active(player, q.id())) return Component.empty();
        End end = q.ends().stream().filter(e -> e.node() == node).findFirst().orElse(null);
        List<JournalEntry.Effect> effects = end == null ? List.of() : effects(player, q, end);
        MutableComponent out = Component.empty();
        effects.forEach(e -> out.append("  ").append(e.line()));
        return effects.isEmpty() ? Component.empty() : out;
    }

    /** The quests that fail if the player answers so, because the one it leads to can't go together with them; empty when there are none. */
    public static Component optionHint(ServerPlayer player, QuestStartNode node) {
        Quest q = QuestIndex.get().quest(node.quest());
        MutableComponent out = Component.empty();
        if (q == null || !QuestSettings.get().shown().optionHints() || !QuestEngine.available(player, q)) return out;
        for (Quest other : QuestEngine.givingWay(player, q)) {
            out.append("  ").append(Component.translatable("npcs_ld.quest.hint.fails", title(player, other)).withStyle(net.minecraft.ChatFormatting.RED));
        }
        return out;
    }

    private static Component title(ServerPlayer player, Quest q) {
        return q.start() == null || q.start().about().title().getString().isBlank() ? Component.literal(q.id()) : say(player, q.start().about().title());
    }

    // ---------------------------------------------------------------- words

    private static Component name(ServerPlayer player, UUID npc) {
        Placements.Placement p = Placements.get(player.server).of(npc);
        return p == null ? NOBODY : p.name();
    }

    private static Component say(ServerPlayer player, Component text) { return Placeholders.apply(text, player, null); }

    /** Why it failed, in words. */
    static Component failure(ServerPlayer player, Quest q, @Nullable Progress p) {
        String why = p == null || p.failure == null ? QuestEngine.TOLD : p.failure;
        Component own = q.fails().stream().filter(f -> f.ref().node().equals(why)).findFirst().map(f -> f.node().text()).orElse(Component.empty());
        if (!own.getString().isBlank()) return say(player, own);
        return Component.translatable("npcs_ld.quest.failed." + switch (why) {
            case QuestEngine.TIME, QuestEngine.DEATH, QuestEngine.CLOSED -> why;
            default -> QuestEngine.TOLD;
        });
    }

    static void notice(ServerPlayer player, Quest q, boolean completed, Component text) {
        QuestSettings.Shown shown = QuestSettings.get().shown();
        if (!shown.notices() || !shown.journal() || q.start() == null) return;
        DialogNetwork.INSTANCE.sendToPlayer(player, new JournalPayloads.Notice(completed, title(player, q), say(player, text), icon(q.start().about())));
    }
}
