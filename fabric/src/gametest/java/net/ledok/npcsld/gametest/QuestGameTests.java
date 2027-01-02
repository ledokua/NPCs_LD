package net.ledok.npcsld.gametest;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.ledok.npcsld.api.Quests;
import net.ledok.npcsld.quest.QuestEngine;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;

import static net.ledok.npcsld.gametest.Tester.*;

/** The rules of taking, going on and ending, and quests whose dialog is changed under their players. */
public class QuestGameTests implements FabricGameTest {
    private static String start(String quest, String rest) { return node("quest_start", "s", "\"quest\":\"" + quest + "\",\"title\":\"" + quest + "\"" + (rest.isEmpty() ? "" : "," + rest)); }

    private static String event(String event, int amount) {
        return "{\"condition\":{\"type\":\"npcs_ld:event\",\"event\":\"" + event + "\",\"amount\":" + amount + "},\"text\":\"" + event + "\",\"id\":\"" + event + "\"}";
    }

    private static String bring(String item, int count, boolean optional) {
        return "{\"condition\":{\"type\":\"npcs_ld:item\",\"item\":\"minecraft:" + item + "\",\"count\":" + count + "},\"hand_in\":true,\"optional\":" + optional + "}";
    }

    private static void quest(String quest, String rest) {
        dialog(quest, list(start(quest, rest), node("quest_end", "e", "\"quest\":\"" + quest + "\",\"needs_ready\":false")), edge("s", "next", "e"), "");
    }

    private static boolean done(Tester t, String quest, String objective) {
        return QuestEngine.test(t.player, new net.ledok.npcsld.dialog.condition.QuestCondition(quest, net.ledok.npcsld.dialog.condition.QuestCondition.State.ANY,
                java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.of(objective)));
    }

    private static void finish(Tester t, String quest) {
        var q = net.ledok.npcsld.quest.QuestIndex.get().quest(quest);
        QuestEngine.complete(t.player, q, q.ends().getFirst().node());
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void takingOneSideFailsTheOther(GameTestHelper helper) {
        quest("gt_red", "\"closes\":[\"gt_blue\"],\"objectives\":[" + event("x", 1) + "]");
        quest("gt_blue", "\"objectives\":[" + event("x", 1) + "]");
        Tester t = new Tester(helper);
        check(Quests.take(t.player, "gt_red", null), "red can be taken");
        check(Quests.take(t.player, "gt_blue", null), "blue can be taken with red under way");
        check(Quests.isFailed(t.player, "gt_red"), "red has failed by it");
        check(!Quests.isAvailable(t.player, "gt_red"), "there is no way back to red as long as blue is under way");
        check(!Quests.take(t.player, "gt_red", null) && Quests.isActive(t.player, "gt_blue"), "and trying changes nothing");
        Quests.fail(t.player, "gt_blue");
        check(Quests.isAvailable(t.player, "gt_red"), "red is open again once blue has failed");
        Quests.take(t.player, "gt_red", null);
        finish(t, "gt_red");
        check(Quests.isCompleted(t.player, "gt_red"), "red is completed");
        check(!Quests.isAvailable(t.player, "gt_blue"), "which closes blue for good");
        t.done();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theAnswerSaysWhatItFails(GameTestHelper helper) {
        quest("gt_old_side", "\"objectives\":[" + event("x", 1) + "]");
        dialog("gt_new_side", list(line("ask"), node("option", "join", "\"text\":\"join\""), start("gt_new_side", "\"closes\":[\"gt_old_side\"]")),
                list(edge("ask", "options", "join"), edge("join", "next", "s")), "ask");
        Tester t = new Tester(helper);
        var node = (net.ledok.npcsld.dialog.node.QuestStartNode) net.ledok.npcsld.dialog.DialogManager.get().graph(id("gt_new_side")).node("s");
        check(net.ledok.npcsld.quest.QuestFeed.optionHint(t.player, node).getString().isEmpty(), "nothing to fail, nothing to say");
        Quests.take(t.player, "gt_old_side", null);
        String hint = net.ledok.npcsld.quest.QuestFeed.optionHint(t.player, node).getString();
        check(hint.contains("gt_old_side") || hint.contains("npcs_ld.quest.hint.fails"), "the quest that fails is named: '" + hint + "'");
        t.done();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void repeatingAQuestLocksNothing(GameTestHelper helper) {
        quest("gt_daily", "\"repeat_after\":0,\"objectives\":[" + event("x", 1) + "]");
        quest("gt_after", "\"after\":[\"gt_daily\"]");
        Tester t = new Tester(helper);
        check(!Quests.isAvailable(t.player, "gt_after"), "the later one waits for the first time");
        Quests.take(t.player, "gt_daily", null);
        finish(t, "gt_daily");
        check(Quests.isAvailable(t.player, "gt_after"), "and is open then");
        check(Quests.take(t.player, "gt_daily", null), "the daily one is taken again");
        check(Quests.isAvailable(t.player, "gt_after"), "and the later one stays open");
        t.done();
    }

    /** Half a second with a comma missing must not cost anybody anything. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void aBrokenFileLeavesProgressAlone(GameTestHelper helper) {
        String nodes = list(start("gt_broken", "\"objectives\":[" + list(event("gt_wolf", 5), bring("iron_ingot", 3, false)) + "]"), node("quest_end", "e", "\"quest\":\"gt_broken\"")), edges = edge("s", "next", "e");
        dialog("gt_broken", nodes, edges, "");
        Tester t = new Tester(helper);
        Quests.take(t.player, "gt_broken", null);
        Quests.event(t.player, "gt_wolf", 4);
        t.give(Items.IRON_INGOT, 2);
        QuestEngine.deliver(t.player, "gt_broken");
        t.has(Items.IRON_INGOT, 0);
        for (String broken : new String[] { "{ \"nodes\": [ oops", json(nodes.replace("minecraft:iron_ingot", "gone_mod:ingot"), edges, "") }) {
            write("gt_broken", broken);
            QuestEngine.deliver(t.player, "gt_broken"); // looks at the quest at once
            Quests.event(t.player, "gt_wolf", 1);
            check(!done(t, "gt_broken", "gt_wolf"), "nothing is counted while the file is broken");
        }
        write("gt_broken", json(nodes, edges, ""));
        Quests.event(t.player, "gt_wolf", 1);
        check(done(t, "gt_broken", "gt_wolf"), "4 wolves before and 1 now are 5");
        t.give(Items.IRON_INGOT, 1);
        QuestEngine.deliver(t.player, "gt_broken");
        check(QuestEngine.ready(t.player, net.ledok.npcsld.quest.QuestIndex.get().quest("gt_broken")), "2 ingots before and 1 now are 3");
        t.done();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void objectivesKeepTheirCountWhereverTheyMove(GameTestHelper helper) {
        quest("gt_edit", "\"objectives\":[" + list(event("gt_a", 3), event("gt_b", 3)) + "]");
        Tester t = new Tester(helper);
        Quests.take(t.player, "gt_edit", null);
        Quests.event(t.player, "gt_a", 3);
        Quests.event(t.player, "gt_b", 1);
        quest("gt_edit", "\"objectives\":[" + list(event("gt_c", 2), event("gt_b", 2), event("gt_a", 3)) + "]");
        Quests.event(t.player, "gt_b", 1);
        check(done(t, "gt_edit", "gt_a"), "a is still done, in its new place");
        check(done(t, "gt_edit", "gt_b"), "b had 1 and needs 2 now");
        check(!done(t, "gt_edit", "gt_c"), "c is new and begins at nothing");
        t.done();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aStepThatWasTakenOutLeadsBack(GameTestHelper helper) {
        String start = start("gt_steps", "\"objectives\":[" + event("gt_first", 2) + "]"), end = node("quest_end", "e", "\"quest\":\"gt_steps\"");
        String second = node("quest_step", "two", "\"quest\":\"gt_steps\",\"step\":2,\"objectives\":[" + event("gt_second", 1) + "]");
        dialog("gt_steps", list(start, second, end), list(edge("s", "advanced", "two"), edge("two", "next", "e")), "");
        Tester t = new Tester(helper);
        Quests.take(t.player, "gt_steps", null);
        Quests.event(t.player, "gt_first", 2);
        check(Quests.step(t.player, "gt_steps") == 2, "the quest went on by itself");
        dialog("gt_steps", list(start, end), edge("s", "next", "e"), "");
        helper.runAfterDelay(25, () -> { // everybody's quests are looked at once a second
            check(Quests.step(t.player, "gt_steps") == 1, "back at step 1; it is at " + Quests.step(t.player, "gt_steps"));
            t.done();
        });
    }

    /** What is optional is taken when it is enough; an ending of a later step takes nothing at all. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void theEndTakesOnlyWhatCounts(GameTestHelper helper) {
        String end = node("quest_end", "e", "\"quest\":\"gt_gems\"");
        dialog("gt_gems", list(start("gt_gems", "\"objectives\":[" + list(bring("iron_ingot", 2, false), bring("emerald", 5, true)) + "]"), end), "", "e");
        Tester t = new Tester(helper);
        Quests.take(t.player, "gt_gems", null);
        t.give(Items.IRON_INGOT, 2);
        t.give(Items.EMERALD, 3);
        t.talk("gt_gems", null);
        check(Quests.isCompleted(t.player, "gt_gems"), "it is handed in");
        t.has(Items.IRON_INGOT, 0);
        t.has(Items.EMERALD, 3);

        dialog("gt_far", list(start("gt_far", "\"objectives\":[" + bring("iron_ingot", 2, false) + "]"), node("quest_step", "two", "\"quest\":\"gt_far\",\"step\":2"),
                node("quest_end", "e", "\"quest\":\"gt_far\"")), "", "e");
        Quests.take(t.player, "gt_far", null);
        t.give(Items.IRON_INGOT, 1);
        t.talk("gt_far", null);
        check(Quests.isActive(t.player, "gt_far"), "the ending belongs to step 2");
        t.has(Items.IRON_INGOT, 1);
        t.done();
    }
}
