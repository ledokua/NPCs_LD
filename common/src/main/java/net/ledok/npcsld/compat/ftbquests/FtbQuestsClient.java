package net.ledok.npcsld.compat.ftbquests;

import net.ledok.npcsld.util.Codecs;
import dev.ftb.mods.ftbquests.client.ClientQuestFile;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.QuestObjectBase;
import dev.ftb.mods.ftbquests.quest.reward.Reward;
import dev.ftb.mods.ftbquests.quest.task.Task;
import net.ledok.npcsld.api.NpcsLdClientAddon;
import net.ledok.npcsld.client.editor.Forms;
import net.ledok.npcsld.client.editor.Forms.Field;
import net.ledok.npcsld.client.editor.Forms.Form;
import net.ledok.npcsld.client.editor.SuggestionPicker;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static net.ledok.npcsld.compat.ftbquests.FtbQuestsCompat.*;

/** Editor forms and pickers for {@link FtbQuestsCompat}. Pickers list "code  title"; the code is what is kept. */
public final class FtbQuestsClient implements NpcsLdClientAddon {
    @Override
    public void registerClient() {
        Forms.group(MOD_ID, "FTB Quests");
        // Lets a wait_for advance when the player actually opens the quest book (screen_open condition).
        net.ledok.npcsld.client.watch.ClientScreenAliases.register("ftbquests:book",
                s -> s instanceof dev.ftb.mods.ftblibrary.ui.ScreenWrapper w
                        && w.getGui() instanceof dev.ftb.mods.ftbquests.client.gui.quests.QuestScreen);
        SuggestionPicker.register("@ftb_quests", () -> objects(Quest.class));
        SuggestionPicker.register("@ftb_tasks", () -> objects(Task.class));
        SuggestionPicker.register("@ftb_rewards", () -> objects(Reward.class));
        SuggestionPicker.register("@ftb_chapters", () -> objects(dev.ftb.mods.ftbquests.quest.Chapter.class));

        Forms.condition(QUEST, "quest state", () -> new QuestCondition("", QuestState.COMPLETED), Form.of(
                new Field<>("quest", Field.Kind.RESOURCE, List.of("@ftb_quests"), QuestCondition::quest,
                        (c, v) -> new QuestCondition(code(v), c.state())),
                new Field<>("must be", Field.Kind.ENUM, List.of("completed", "started", "available"),
                        c -> Codecs.key(c.state()),
                        (c, v) -> new QuestCondition(c.quest(), QuestState.valueOf(v.toUpperCase(Locale.ROOT))))));

        Forms.condition(TASK, "task state", () -> new TaskCondition("", QuestState.COMPLETED), Form.of(
                new Field<>("task", Field.Kind.RESOURCE, List.of("@ftb_tasks"), TaskCondition::task,
                        (c, v) -> new TaskCondition(code(v), c.state())),
                new Field<>("must be", Field.Kind.ENUM, List.of("completed", "started", "available"),
                        c -> Codecs.key(c.state()),
                        (c, v) -> new TaskCondition(c.task(), QuestState.valueOf(v.toUpperCase(Locale.ROOT))))));

        Forms.condition(REWARD_CLAIMED, "reward claimed", () -> new RewardClaimedCondition(RewardScope.REWARD, ""), Form.of(
                new Field<>("check", Field.Kind.ENUM, List.of("reward", "quest"), c -> Codecs.key(c.scope()),
                        (c, v) -> new RewardClaimedCondition(RewardScope.valueOf(v.toUpperCase(Locale.ROOT)), c.code())),
                new Field<>("reward (or quest, for 'all its rewards') code", Field.Kind.RESOURCE,
                        List.of("@ftb_rewards", "@ftb_quests"), RewardClaimedCondition::code,
                        (c, v) -> new RewardClaimedCondition(c.scope(), code(v)))));

        Forms.action(COMPLETE, "complete quest / task / chapter", () -> new CompleteAction(Target.QUEST, ""), Form.of(
                new Field<>("what", Field.Kind.ENUM, List.of("quest", "task", "chapter"), a -> Codecs.key(a.target()),
                        (a, v) -> new CompleteAction(Target.valueOf(v.toUpperCase(Locale.ROOT)), a.code())),
                new Field<>("quest / task / chapter code", Field.Kind.RESOURCE,
                        List.of("@ftb_quests", "@ftb_tasks", "@ftb_chapters"), CompleteAction::code,
                        (a, v) -> new CompleteAction(a.target(), code(v)))));

        Forms.action(RESET, "reset quest / task / chapter", () -> new ResetAction(Target.QUEST, ""), Form.of(
                new Field<>("what", Field.Kind.ENUM, List.of("quest", "task", "chapter"), a -> Codecs.key(a.target()),
                        (a, v) -> new ResetAction(Target.valueOf(v.toUpperCase(Locale.ROOT)), a.code())),
                new Field<>("quest / task / chapter code", Field.Kind.RESOURCE,
                        List.of("@ftb_quests", "@ftb_tasks", "@ftb_chapters"),
                        ResetAction::code, (a, v) -> new ResetAction(a.target(), code(v)))));

        Forms.action(CLAIM_REWARD, "claim reward", () -> new ClaimRewardAction(""), Form.of(
                new Field<>("reward", Field.Kind.RESOURCE, List.of("@ftb_rewards"), ClaimRewardAction::code,
                        (a, v) -> new ClaimRewardAction(code(v)))));

        Forms.action(OPEN_BOOK, "open quest book", () -> new OpenBookAction(""), Form.of(
                new Field<>("quest (empty = where the player left it)", Field.Kind.RESOURCE, List.of("@ftb_quests"),
                        OpenBookAction::quest, (a, v) -> new OpenBookAction(code(v)))));
    }

    /** The picker hands back "code  title"; keep the code. A hand-typed bare code passes through. */
    private static String code(String picked) {
        String t = picked.trim();
        int space = t.indexOf(' ');
        return space < 0 ? t : t.substring(0, space);
    }

    private static List<String> objects(Class<? extends QuestObjectBase> type) {
        List<String> out = new ArrayList<>();
        if (!ClientQuestFile.exists()) return out;
        for (QuestObjectBase o : ClientQuestFile.INSTANCE.getAllObjects()) {
            if (type.isInstance(o)) out.add(o.getCodeString() + "  " + o.getTitle().getString());
        }
        return out;
    }
}
