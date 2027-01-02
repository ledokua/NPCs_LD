package net.ledok.npcsld.compat.ftbquests;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.architectury.networking.NetworkManager;
import dev.ftb.mods.ftblibrary.icon.Icons;
import dev.ftb.mods.ftbquests.net.OpenQuestBookMessage;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.QuestObjectBase;
import dev.ftb.mods.ftbquests.quest.ServerQuestFile;
import dev.ftb.mods.ftbquests.quest.TeamData;
import dev.ftb.mods.ftbquests.quest.reward.Reward;
import dev.ftb.mods.ftbquests.quest.task.Task;
import dev.ftb.mods.ftbquests.quest.task.TaskTypes;
import dev.ftb.mods.ftbquests.util.ProgressChange;
import net.ledok.npcsld.api.DialogEvents;
import net.ledok.npcsld.api.NpcsLdAddon;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.action.ActionType;
import net.ledok.npcsld.dialog.action.ActionTypes;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.ConditionType;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.ledok.npcsld.npc.NpcEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.Optional;
import java.util.OptionalLong;

/**
 * FTB Quests: conditions on quest progress, actions that complete quests and tasks, claim rewards and
 * open the quest book — and a quest task completed by talking to an NPC. Quest objects are referenced by
 * FTB's hex code string, the same one the quest book shows. Progress is per team, as it is in FTB.
 */
public final class FtbQuestsCompat implements NpcsLdAddon {
    public static final String MOD_ID = "ftbquests";

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID, path); }

    static OptionalLong parseCode(String code) {
        try { return OptionalLong.of(QuestObjectBase.parseCodeString(code.trim())); }
        catch (RuntimeException e) { return OptionalLong.empty(); }
    }

    static Optional<ServerQuestFile> file() {
        return Optional.ofNullable(ServerQuestFile.INSTANCE);
    }

    static Optional<TeamData> team(DialogContext ctx) {
        return file().flatMap(f -> f.getTeamData(ctx.player()));
    }

    // ---------------------------------------------------------------- conditions

    public enum QuestState {
        COMPLETED, STARTED, AVAILABLE;
        public static final Codec<QuestState> CODEC = Codecs.lowercaseEnum(QuestState.class);
    }

    public record QuestCondition(String quest, QuestState state) implements Condition {
        public static final MapCodec<QuestCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("quest").forGetter(QuestCondition::quest),
                QuestState.CODEC.optionalFieldOf("state", QuestState.COMPLETED).forGetter(QuestCondition::state)
        ).apply(i, QuestCondition::new));
        @Override public ConditionType<?> type() { return QUEST; }
        @Override public boolean test(DialogContext ctx) {
            OptionalLong id = parseCode(quest);
            if (id.isEmpty()) return false;
            return team(ctx).map(data -> {
                Quest q = ServerQuestFile.INSTANCE.getQuest(id.getAsLong());
                if (q == null) return false;
                return switch (state) {
                    case COMPLETED -> data.isCompleted(q);
                    case STARTED -> data.isStarted(q);
                    case AVAILABLE -> !data.isCompleted(q) && data.canStartTasks(q);
                };
            }).orElse(false);
        }
    }

    /** One task's progress: completed, started, or available (its quest is unlocked, task not done). */
    public record TaskCondition(String task, QuestState state) implements Condition {
        public static final MapCodec<TaskCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("task").forGetter(TaskCondition::task),
                QuestState.CODEC.optionalFieldOf("state", QuestState.COMPLETED).forGetter(TaskCondition::state)
        ).apply(i, TaskCondition::new));
        @Override public ConditionType<?> type() { return TASK; }
        @Override public boolean test(DialogContext ctx) {
            OptionalLong id = parseCode(task);
            if (id.isEmpty()) return false;
            return team(ctx).map(data -> {
                Task t = ServerQuestFile.INSTANCE.getTask(id.getAsLong());
                if (t == null) return false;
                return switch (state) {
                    case COMPLETED -> data.isCompleted(t);
                    case STARTED -> data.isStarted(t);
                    case AVAILABLE -> !data.isCompleted(t) && data.canStartTasks(t.getQuest());
                };
            }).orElse(false);
        }
    }

    public enum RewardScope {
        REWARD, QUEST;
        public static final Codec<RewardScope> CODEC = Codecs.lowercaseEnum(RewardScope.class);
    }

    /**
     * The player has claimed a reward — one reward by its code, or every reward of a quest (which also
     * requires the quest itself to be completed). Claims are per player, unlike task progress.
     */
    public record RewardClaimedCondition(RewardScope scope, String code) implements Condition {
        public static final MapCodec<RewardClaimedCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                RewardScope.CODEC.optionalFieldOf("scope", RewardScope.REWARD).forGetter(RewardClaimedCondition::scope),
                Codec.STRING.fieldOf("code").forGetter(RewardClaimedCondition::code)
        ).apply(i, RewardClaimedCondition::new));
        @Override public ConditionType<?> type() { return REWARD_CLAIMED; }
        @Override public boolean test(DialogContext ctx) {
            OptionalLong id = parseCode(code);
            if (id.isEmpty()) return false;
            java.util.UUID player = ctx.player().getUUID();
            return team(ctx).map(data -> switch (scope) {
                case REWARD -> {
                    Reward r = ServerQuestFile.INSTANCE.getReward(id.getAsLong());
                    yield r != null && data.isRewardClaimed(player, r);
                }
                case QUEST -> {
                    Quest q = ServerQuestFile.INSTANCE.getQuest(id.getAsLong());
                    yield q != null && data.isCompleted(q) && !data.hasUnclaimedRewards(player, q);
                }
            }).orElse(false);
        }
    }

    // ---------------------------------------------------------------- actions

    public enum Target {
        QUEST, TASK, CHAPTER;
        public static final Codec<Target> CODEC = Codecs.lowercaseEnum(Target.class);
    }

    /** Complete a whole quest (every task filled), one task, or a whole chapter (every quest in it). */
    public record CompleteAction(Target target, String code) implements Action {
        public static final MapCodec<CompleteAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Target.CODEC.optionalFieldOf("target", Target.QUEST).forGetter(CompleteAction::target),
                Codec.STRING.fieldOf("code").forGetter(CompleteAction::code)
        ).apply(i, CompleteAction::new));
        @Override public ActionType<?> type() { return COMPLETE; }
        @Override public void execute(DialogContext ctx) {
            OptionalLong id = parseCode(code);
            if (id.isEmpty()) return;
            team(ctx).ifPresent(data -> {
                ServerQuestFile f = ServerQuestFile.INSTANCE;
                switch (target) {
                    case QUEST -> {
                        Quest q = f.getQuest(id.getAsLong());
                        if (q != null) for (Task t : q.getTasks()) data.setProgress(t, t.getMaxProgress());
                    }
                    case TASK -> {
                        Task t = f.getTask(id.getAsLong());
                        if (t != null) data.setProgress(t, t.getMaxProgress());
                    }
                    case CHAPTER -> {
                        dev.ftb.mods.ftbquests.quest.Chapter c = f.getChapter(id.getAsLong());
                        if (c != null) for (Quest q : c.getQuests()) for (Task t : q.getTasks()) data.setProgress(t, t.getMaxProgress());
                    }
                }
            });
        }
    }

    /**
     * Winds a quest, one task or a whole chapter back to zero through FTB's own reset path
     * ({@code forceProgress}), the same thing its "reset progress" admin command does — a quest reset
     * clears its tasks and the player's claimed rewards too, and a chapter reset cascades over every
     * quest in it. The repeatable-quest loop: claim rewards, then reset.
     */
    public record ResetAction(Target target, String code) implements Action {
        public static final MapCodec<ResetAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Target.CODEC.optionalFieldOf("target", Target.QUEST).forGetter(ResetAction::target),
                Codec.STRING.fieldOf("code").forGetter(ResetAction::code)
        ).apply(i, ResetAction::new));
        @Override public ActionType<?> type() { return RESET; }
        @Override public void execute(DialogContext ctx) {
            OptionalLong id = parseCode(code);
            if (id.isEmpty()) return;
            team(ctx).ifPresent(data -> {
                ServerQuestFile f = ServerQuestFile.INSTANCE;
                QuestObjectBase o = switch (target) {
                    case QUEST -> f.getQuest(id.getAsLong());
                    case TASK -> f.getTask(id.getAsLong());
                    case CHAPTER -> f.getChapter(id.getAsLong()); // forceProgress cascades to every quest in it
                };
                if (o != null) o.forceProgress(data, new ProgressChange(o, ctx.player().getUUID()).setReset(true));
            });
        }
    }

    public record ClaimRewardAction(String code) implements Action {
        public static final MapCodec<ClaimRewardAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("code").forGetter(ClaimRewardAction::code)
        ).apply(i, ClaimRewardAction::new));
        @Override public ActionType<?> type() { return CLAIM_REWARD; }
        @Override public void execute(DialogContext ctx) {
            OptionalLong id = parseCode(code);
            if (id.isEmpty() || !(ctx.player() instanceof ServerPlayer player)) return;
            team(ctx).ifPresent(data -> {
                Reward r = ServerQuestFile.INSTANCE.getReward(id.getAsLong());
                if (r != null) data.claimReward(player, r, true);
            });
        }
    }

    /** Opens the quest book on the client; with a quest code, on that quest. */
    public record OpenBookAction(String quest) implements Action {
        public static final MapCodec<OpenBookAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.optionalFieldOf("quest", "").forGetter(OpenBookAction::quest)
        ).apply(i, OpenBookAction::new));
        @Override public ActionType<?> type() { return OPEN_BOOK; }
        @Override public void execute(DialogContext ctx) {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            long id = quest.isBlank() ? 0L : parseCode(quest).orElse(0L);
            NetworkManager.sendToPlayer(player, new OpenQuestBookMessage(id));
        }
    }

    // ---------------------------------------------------------------- registration

    public static final ConditionType<QuestCondition> QUEST = new ConditionType<>(QuestCondition.CODEC);
    public static final ConditionType<TaskCondition> TASK = new ConditionType<>(TaskCondition.CODEC);
    public static final ConditionType<RewardClaimedCondition> REWARD_CLAIMED = new ConditionType<>(RewardClaimedCondition.CODEC);
    public static final ActionType<CompleteAction> COMPLETE = new ActionType<>(CompleteAction.CODEC);
    public static final ActionType<ResetAction> RESET = new ActionType<>(ResetAction.CODEC);
    public static final ActionType<ClaimRewardAction> CLAIM_REWARD = new ActionType<>(ClaimRewardAction.CODEC);
    public static final ActionType<OpenBookAction> OPEN_BOOK = new ActionType<>(OpenBookAction.CODEC);

    @Override
    public void register() {
        ConditionTypes.REGISTRY.register(id("quest"), QUEST);
        ConditionTypes.REGISTRY.register(id("task"), TASK);
        ConditionTypes.REGISTRY.register(id("reward_claimed"), REWARD_CLAIMED);
        ActionTypes.REGISTRY.register(id("complete"), COMPLETE);
        ActionTypes.REGISTRY.register(id("reset"), RESET);
        ActionTypes.REGISTRY.register(id("claim_reward"), CLAIM_REWARD);
        ActionTypes.REGISTRY.register(id("open_book"), OPEN_BOOK);

        // The inverse direction: a quest task that talking to an NPC completes.
        NpcTalkTask.TYPE = TaskTypes.register(ResourceLocation.fromNamespaceAndPath("npcs_ld", "talk_to_npc"),
                NpcTalkTask::new, () -> Icons.CHAT);
        DialogEvents.STARTED.add(FtbQuestsCompat::onConversationStarted);
    }

    private static void onConversationStarted(ServerPlayer player, Entity npc, ResourceLocation dialog) {
        ServerQuestFile f = ServerQuestFile.INSTANCE;
        if (f == null) return;
        var session = net.ledok.npcsld.dialog.runtime.DialogSessions.get(player);
        if (session != null && !session.begunByPlayer()) return; // nobody went to talk to anybody
        String name = npc instanceof NpcEntity n ? n.data().name().getString() : npc != null ? npc.getName().getString() : "";
        f.getTeamData(player).ifPresent(data -> {
            if (data.isLocked()) return;
            for (Task task : f.getAllTasks()) {
                if (task instanceof NpcTalkTask talk && talk.matches(dialog, name)
                        && data.canStartTasks(task.getQuest()) && !data.isCompleted(task)) {
                    data.addProgress(task, 1);
                }
            }
        });
    }
}
