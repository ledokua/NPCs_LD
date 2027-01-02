package net.ledok.npcsld.gametest;

import com.google.gson.JsonParser;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.ledok.npcsld.dialog.runtime.DialogSession;
import net.ledok.npcsld.dialog.runtime.DialogSessions;
import net.ledok.npcsld.network.DialogPayloads;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** A player with a connection that leads nowhere, and dialogs written as JSON. Each test has ids of its own: they run side by side. */
final class Tester {
    final GameTestHelper helper;
    ServerPlayer player;

    Tester(GameTestHelper helper) {
        this.helper = helper;
        helper.getLevel().getServer().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(false, helper.getLevel().getServer());
        player = join(helper);
    }

    static ServerPlayer join(GameTestHelper helper) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        return p;
    }

    static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath("world", "gametest/" + name); }

    static Path file(String name) { return DialogManager.get().worldDialogsDir().resolve("gametest").resolve(name + ".json"); }

    static String json(String nodes, String edges, String entry) {
        return "{\"nodes\":[" + nodes + "],\"edges\":[" + edges + "],\"entries\":[" + (entry.isEmpty() ? "" : "{\"target\":\"" + entry + "\"}") + "]}";
    }

    static void dialog(String name, String nodes, String edges, String entry) {
        try {
            DialogManager.get().saveLocal(id(name), DialogGraph.CODEC.parse(DialogManager.ops(), JsonParser.parseString(json(nodes, edges, entry))).getOrThrow());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The file as a person would leave it, whatever is in it. */
    static void write(String name, String text) {
        try {
            Files.createDirectories(file(name).getParent());
            Files.writeString(file(name), text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        DialogManager.get().reloadLocal();
    }

    static String node(String type, String id, String rest) { return "{\"type\":\"npcs_ld:" + type + "\",\"id\":\"" + id + "\"" + (rest.isEmpty() ? "" : "," + rest) + "}"; }

    static String line(String id) { return node("dialog", id, "\"text\":\"" + id + "\""); }

    static String give(String id, String item) { return node("action", id, "\"actions\":[{\"type\":\"npcs_ld:give_item\",\"item\":\"minecraft:" + item + "\",\"count\":1}]"); }

    static String edge(String from, String port, String to) { return "{\"from\":\"" + from + "\",\"from_port\":\"" + port + "\",\"to\":\"" + to + "\"}"; }

    static String list(String... parts) { return String.join(",", parts); }

    DialogSession talk(String name, Entity npc) { return DialogSessions.open(player, npc, id(name)); }

    DialogSession session() { return DialogSessions.get(player); }

    String at() {
        DialogSession s = session();
        return s == null ? "no conversation" : s.isWaiting() ? "a wait" : s.currentNode() == null ? "nowhere" : s.currentNode().id();
    }

    void answer(int option) {
        DialogSession s = session();
        check(s != null, "there is a conversation to answer in");
        DialogSessions.handleChoose(player, new DialogPayloads.Choose(s.id(), s.viewId(), option));
    }

    void go() { answer(DialogPayloads.Choose.CONTINUE); }

    String flag(String key) { return PlayerFlagsData.get(player.server).forPlayer(player.getUUID()).get(key).orElse(""); }

    void flag(String key, String value) { PlayerFlagsData.get(player.server).forPlayer(player.getUUID()).set(key, value); }

    int count(Item item) { return player.getInventory().countItem(item); }

    void has(Item item, int count) { check(count(item) == count, "the player has " + count(item) + " × " + item + " and not " + count); }

    void give(Item item, int count) { player.getInventory().add(new ItemStack(item, count)); }

    void die() {
        player.kill();
        check(!player.isAlive(), "the player is dead");
    }

    void respawn() {
        player = player.server.getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
        player.setGameMode(GameType.SURVIVAL);
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new GameTestAssertException("not so: " + what);
    }

    void isAt(String where) { check(at().equals(where), "the conversation is at '" + where + "'; it is at '" + at() + "'"); }

    void leave() { player.connection.disconnect(Component.literal("test done")); }

    void done() {
        leave();
        helper.succeed();
    }
}
