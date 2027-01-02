package net.ledok.npcsld.gametest;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;

import static net.ledok.npcsld.gametest.Tester.*;

/** Conversations whose player does something else meanwhile. */
public class DialogGameTests implements FabricGameTest {
    private static String has(String id, String item) { return node("condition", id, "\"condition\":{\"type\":\"npcs_ld:item\",\"item\":\"minecraft:" + item + "\",\"count\":1}"); }

    /** "I have the iron", said after the iron was put into a chest. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void anAnswerNeedsItsConditionStill(GameTestHelper helper) {
        dialog("sell", list(line("ask"), has("iron", "iron_ingot"), node("option", "sell", "\"text\":\"sell\""), give("pay", "diamond"), node("option", "bye", "\"text\":\"bye\",\"pos\":{\"x\":0,\"y\":100}")),
                list(edge("ask", "options", "iron"), edge("iron", "true", "sell"), edge("sell", "next", "pay"), edge("ask", "options", "bye")), "ask");
        Tester t = new Tester(helper);
        t.give(Items.IRON_INGOT, 1);
        t.talk("sell", null);
        t.player.getInventory().clearContent();
        t.answer(0);
        t.has(Items.DIAMOND, 0);
        t.isAt("ask"); // asked again, now without that answer
        t.give(Items.IRON_INGOT, 1);
        t.talk("sell", null);
        t.answer(0);
        t.has(Items.DIAMOND, 1);
        t.done();
    }

    /** Iron or gold opens the door, and the one the player doesn't have comes first. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void oneOfTwoWaysToAnAnswerIsEnough(GameTestHelper helper) {
        for (String order : new String[] { "iron,gold", "gold,iron" }) {
            String name = "door_" + order.replace(',', '_');
            String[] o = order.split(",");
            dialog(name, list(line("ask"), has("iron", "iron_ingot"), has("gold", "gold_ingot"), node("option", "open", "\"text\":\"open\",\"lock_mode\":\"disable\""), give("door", "oak_door")),
                    list(edge("ask", "options", o[0]), edge("ask", "options", o[1]), edge("iron", "true", "open"), edge("gold", "true", "open"), edge("open", "next", "door")), "ask");
            Tester t = new Tester(helper);
            t.give(Items.GOLD_INGOT, 1);
            t.talk(name, null);
            t.answer(0);
            t.has(Items.OAK_DOOR, 1);
            t.leave();
        }
        helper.succeed();
    }

    /** What is given into a grave is gone. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void aWaitStandsStillForTheDead(GameTestHelper helper) {
        dialog("wait", list(node("wait", "w", "\"ticks\":5"), give("gift", "emerald"), line("there")), list(edge("w", "next", "gift"), edge("gift", "next", "there")), "w");
        Tester t = new Tester(helper);
        t.talk("wait", null);
        t.die();
        helper.runAfterDelay(20, () -> {
            t.has(Items.EMERALD, 0);
            t.respawn();
        });
        helper.runAfterDelay(40, () -> {
            t.has(Items.EMERALD, 1);
            t.isAt("there");
            t.done();
        });
    }

    /** An item that is gone from the game: what follows its action must not happen as if it had been given or taken. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void aNodeReadInPartEndsTheConversation(GameTestHelper helper) {
        write("gap", json(list(node("action", "take", "\"actions\":[{\"type\":\"npcs_ld:clear_item\",\"item\":\"gone_mod:coin\",\"count\":1},{\"type\":\"npcs_ld:give_item\",\"item\":\"minecraft:apple\",\"count\":1}]"),
                give("pay", "diamond")), edge("take", "next", "pay"), "take"));
        Tester t = new Tester(helper);
        t.talk("gap", null);
        t.has(Items.DIAMOND, 0);
        t.has(Items.APPLE, 0);
        t.isAt("no conversation");
        t.done();
    }

    /** In the server's tick, where an error would stop the server, and after a click. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void anErrorCostsOneConversation(GameTestHelper helper) {
        String fail = node("action", "fail", "\"actions\":[{\"type\":\"npcs_ld_gametest:fail\"}]");
        dialog("fail_click", list(line("ask"), fail), edge("ask", "next", "fail"), "ask");
        dialog("fail_tick", list(node("wait", "w", "\"ticks\":2"), fail), edge("w", "next", "fail"), "w");
        Tester t = new Tester(helper);
        t.talk("fail_click", null);
        t.go();
        t.isAt("no conversation");
        t.talk("fail_tick", null);
        helper.runAfterDelay(10, () -> {
            t.isAt("no conversation");
            t.done();
        });
    }

    /** A wait may last for days, and the quest has something to say today. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 200)
    public void aQuestSpeaksPastAWait(GameTestHelper helper) {
        dialog("days", node("wait_for", "w", "\"conditions\":[{\"type\":\"npcs_ld:flag\",\"key\":\"gt_never\"}]"), "", "w");
        dialog("speaks", list(node("quest_start", "s", "\"quest\":\"gt_speaks\",\"title\":\"Speaks\",\"objectives\":[{\"condition\":{\"type\":\"npcs_ld:event\",\"event\":\"gt_speak\"},\"text\":\"x\"}]"),
                line("well_done"), node("option", "thanks", "\"text\":\"thanks\""), give("gift", "emerald")),
                list(edge("s", "advanced", "well_done"), edge("well_done", "options", "thanks"), edge("thanks", "next", "gift")), "s");
        Tester t = new Tester(helper);
        net.ledok.npcsld.api.Quests.take(t.player, "gt_speaks", null);
        t.talk("days", null);
        t.isAt("a wait");
        net.ledok.npcsld.api.Quests.event(t.player, "gt_speak", 1);
        helper.runAfterDelay(50, () -> {
            t.isAt("well_done");
            t.answer(0);
            t.has(Items.EMERALD, 1);
        });
        helper.runAfterDelay(60, () -> {
            t.isAt("a wait");
            t.done();
        });
    }

    /** The dialog of a parked wait is broken when the player joins, and mended later. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void aParkedWaitOutlastsABrokenFile(GameTestHelper helper) {
        String nodes = list(node("wait_for", "w", "\"conditions\":[{\"type\":\"npcs_ld:flag\",\"key\":\"gt_later\"}]"), give("gift", "emerald")), edges = edge("w", "success", "gift");
        dialog("later", nodes, edges, "w");
        Tester t = new Tester(helper);
        t.talk("later", null);
        net.ledok.npcsld.dialog.runtime.DialogSessions.onDisconnect(t.player);
        write("later", "{ \"nodes\": [ oops");
        net.ledok.npcsld.dialog.runtime.DialogSessions.onJoin(t.player);
        helper.runAfterDelay(5, () -> {
            t.isAt("no conversation");
            write("later", json(nodes, edges, "w"));
            net.ledok.npcsld.dialog.runtime.DialogSessions.onJoin(t.player);
        });
        helper.runAfterDelay(10, () -> {
            t.isAt("a wait");
            t.flag("gt_later", "true");
        });
        helper.runAfterDelay(30, () -> {
            t.has(Items.EMERALD, 1);
            t.done();
        });
    }
}
