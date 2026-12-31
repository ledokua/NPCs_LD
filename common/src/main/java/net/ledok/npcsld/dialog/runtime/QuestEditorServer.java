package net.ledok.npcsld.dialog.runtime;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.node.QuestStartNode;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.QuestEditorPayloads;
import net.ledok.npcsld.quest.Placements;
import net.ledok.npcsld.quest.QuestChecks;
import net.ledok.npcsld.quest.QuestEngine;
import net.ledok.npcsld.quest.QuestHooks;
import net.ledok.npcsld.quest.QuestIndex;
import net.ledok.npcsld.quest.QuestSettings;
import net.ledok.npcsld.quest.QuestTemplates;
import net.ledok.npcsld.reputation.Reputation;
import net.ledok.npcsld.reputation.ReputationManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;


/**
 * Answers what the editor asks about quests and reputation. Subjects:
 * <pre>
 * reputations                        every definition, whether it can be written, its problems
 * reputation_save / _delete  (id)    write or remove a world: / config: one
 * quests                             every quest with its steps, endings and problems, and how far the asker is
 * quest_test                 (id)    take, step:N, complete:ending, fail, forget: try it on oneself
 * settings / settings_save           config/npcs_ld/quests.json
 * templates                          ready pieces to insert
 * template_save / _delete    (id)    the author's own ones
 * npcs                               where every NPC stands, for picking one
 * </pre>
 */
public final class QuestEditorServer {
    private QuestEditorServer() {}

    public static void ask(ServerPlayer player, QuestEditorPayloads.Ask ask) {
        if (!player.hasPermissions(2)) return;
        try {
            answer(player, ask);
        } catch (Exception e) {
            NpcsLd.LOGGER.warn("Editor request {} {} failed", ask.what(), ask.id(), e);
            message(player, false, "npcs_ld.editor.quests.failed", String.valueOf(e.getMessage()));
        }
    }

    /** Have the player's client open the overview. */
    public static void open(ServerPlayer player) {
        DialogNetwork.INSTANCE.sendToPlayer(player, new QuestEditorPayloads.Answer("open", "{}", true, true));
    }

    private static void answer(ServerPlayer player, QuestEditorPayloads.Ask ask) throws Exception {
        switch (ask.what()) {
            case "reputations" -> send(player, ask.what(), reputations());
            case "reputation_save" -> {
                ReputationManager.get().saveLocal(ResourceLocation.parse(ask.id()), read(Reputation.CODEC, ask.json()));
                message(player, true, "npcs_ld.editor.quests.saved", ask.id());
                send(player, "reputations", reputations());
            }
            case "reputation_delete" -> {
                ReputationManager.get().deleteLocal(ResourceLocation.parse(ask.id()));
                message(player, true, "npcs_ld.editor.quests.deleted", ask.id());
                send(player, "reputations", reputations());
            }
            case "quests" -> send(player, ask.what(), quests(player));
            case "quest_test" -> {
                test(player, ask.id(), ask.json());
                send(player, "quests", quests(player));
            }
            case "quest_after" -> {
                after(player, ask.id(), read(Codec.STRING.listOf(), ask.json()));
                send(player, "quests", quests(player));
            }
            case "settings" -> send(player, ask.what(), QuestSettings.full(QuestSettings.get()));
            case "settings_save" -> {
                QuestHooks.settingsChanged(player.server, read(QuestSettings.CODEC, ask.json()));
                message(player, true, "npcs_ld.editor.quests.saved", "config/npcs_ld/quests.json");
                send(player, "settings", QuestSettings.full(QuestSettings.get()));
            }
            case "templates" -> send(player, ask.what(), templates());
            case "template_save" -> {
                QuestTemplates.get().saveLocal(ResourceLocation.parse(ask.id()), read(QuestTemplates.Template.CODEC, ask.json()));
                message(player, true, "npcs_ld.editor.quests.saved", ask.id());
                send(player, "templates", templates());
            }
            case "template_delete" -> {
                QuestTemplates.get().deleteLocal(ResourceLocation.parse(ask.id()));
                message(player, true, "npcs_ld.editor.quests.deleted", ask.id());
                send(player, "templates", templates());
            }
            case "npcs" -> send(player, ask.what(), npcs(player));
            default -> NpcsLd.LOGGER.warn("Unknown editor request {}", ask.what());
        }
    }

    private static <T> T read(Codec<T> codec, String json) {
        return codec.parse(DialogManager.ops(), DialogManager.GSON.fromJson(json, JsonElement.class)).getOrThrow();
    }

    private static <T> JsonElement write(Codec<T> codec, T value) {
        return codec.encodeStart(DialogManager.ops(), value).getOrThrow();
    }

    private static void send(ServerPlayer player, String what, JsonElement json) {
        for (QuestEditorPayloads.Answer part : QuestEditorPayloads.Answer.parts(what, json.toString(), QuestEditorPayloads.MAX_PART)) {
            DialogNetwork.INSTANCE.sendToPlayer(player, part);
        }
    }

    private static void message(ServerPlayer player, boolean ok, String key, String arg) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", ok);
        o.addProperty("key", key);
        o.addProperty("arg", arg);
        DialogNetwork.INSTANCE.sendToPlayer(player, new QuestEditorPayloads.Answer("message", o.toString(), true, true));
    }

    // ---------------------------------------------------------------- the subjects

    private static JsonObject reputations() {
        JsonObject out = new JsonObject();
        new java.util.TreeMap<>(ReputationManager.get().all()).forEach((id, r) -> {
            JsonObject o = new JsonObject();
            o.add("definition", write(Reputation.CODEC, r));
            o.addProperty("writable", EditorServer.isWritable(id));
            JsonArray problems = new JsonArray();
            ReputationManager.get().problems(id).forEach(problems::add);
            o.add("problems", problems);
            out.add(id.toString(), o);
        });
        return out;
    }

    private static JsonObject quests(ServerPlayer player) {
        JsonObject all = new JsonObject();
        for (QuestIndex.Quest q : QuestIndex.get().quests().values()) {
            JsonObject o = new JsonObject();
            o.addProperty("title", q.label());
            if (q.startRef() != null) o.addProperty("start", q.startRef().graph().toString());
            o.addProperty("state", QuestEngine.active(player, q.id()) ? "active" : QuestEngine.completed(player, q.id()) ? "completed"
                    : QuestEngine.failed(player, q.id()) ? "failed" : QuestEngine.available(player, q) ? "available" : "locked");
            o.addProperty("step", QuestEngine.step(player, q.id()));
            if (q.start() != null) {
                o.addProperty("category", q.start().about().category());
                var branch = net.ledok.npcsld.quest.QuestFeed.branches(player.server).get(q.id());
                if (branch != null) o.addProperty("branch", branch.getString());
                o.addProperty("ahead", net.ledok.npcsld.util.Codecs.key(q.start().about().ahead()));
                o.addProperty("writable", EditorServer.isWritable(q.startRef().graph()));
            }
            q.ends().stream().flatMap(e -> e.rewards().items().stream()).findFirst().ifPresent(i ->
                    o.addProperty("reward", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(i.getItem()).toString()));
            JsonArray after = new JsonArray(), closes = new JsonArray(), steps = new JsonArray(), ends = new JsonArray(), fails = new JsonArray();
            q.rules().after().forEach(after::add);
            QuestIndex.get().closedBy(q.id()).forEach(closes::add);
            q.steps().values().forEach(s -> {
                JsonObject step = at(s.ref());
                step.addProperty("step", s.number());
                step.addProperty("text", s.stage().text().getString());
                step.addProperty("objectives", s.stage().objectives().size());
                step.addProperty("advances", s.advances());
                steps.add(step);
            });
            q.ends().forEach(e -> {
                JsonObject end = at(e.ref());
                end.addProperty("outcome", e.node().outcome());
                end.addProperty("from", e.from());
                JsonObject reputation = new JsonObject();
                e.node().ending().reputation().forEach((id, n) -> reputation.addProperty(id.toString(), n));
                end.add("reputation", reputation);
                ends.add(end);
            });
            q.fails().forEach(f -> fails.add(at(f.ref())));
            o.add("after", after);
            o.add("closes", closes);
            o.add("steps", steps);
            o.add("ends", ends);
            o.add("fails", fails);
            all.add(q.id(), o);
        }
        JsonArray problems = new JsonArray();
        QuestChecks.all(player.server).forEach(problems::add);
        JsonObject out = new JsonObject();
        out.add("quests", all);
        out.add("problems", problems);
        return out;
    }

    private static JsonObject at(QuestIndex.Ref ref) {
        JsonObject o = new JsonObject();
        o.addProperty("dialog", ref.graph().toString());
        JsonArray path = new JsonArray();
        ref.path().forEach(path::add);
        o.add("path", path);
        o.addProperty("node", ref.node());
        return o;
    }

    /** Writes into the quest's own dialog which quests it comes after: what the map's lines are. */
    private static void after(ServerPlayer player, String quest, java.util.List<String> after) throws java.io.IOException {
        QuestIndex.Quest q = QuestIndex.get().quest(quest);
        if (q == null || q.start() == null) { message(player, false, "npcs_ld.editor.quests.unknown", quest); return; }
        ResourceLocation dialog = q.startRef().graph();
        if (!EditorServer.isWritable(dialog)) { message(player, false, "npcs_ld.editor.quests.read_only", dialog.toString()); return; }
        if (DialogManager.get().isDamaged(dialog)) { message(player, false, "npcs_ld.editor.quests.damaged", dialog.toString()); return; }
        for (String other : after) {
            if (other.equals(quest) || !q.rules().after().contains(other) && QuestIndex.get().comesAfter(other, quest)) {
                message(player, false, "npcs_ld.editor.quests.circle", q.label());
                return;
            }
        }
        DialogGraph graph = DialogManager.get().graph(dialog);
        if (graph == null) return;
        DialogManager.get().saveLocal(dialog, withAfter(graph, q.startRef().path(), q.startRef().node(), after));
        message(player, true, "npcs_ld.editor.quests.saved", dialog.toString());
    }

    private static DialogGraph withAfter(DialogGraph g, java.util.List<String> path, String node, java.util.List<String> after) {
        if (path.isEmpty()) return g.node(node) instanceof QuestStartNode s ? g.withNode(s.withRules(s.rules().withAfter(after))) : g;
        return g.node(path.get(0)) instanceof GroupNode group ? g.withNode(group.withGraph(withAfter(group.graph(), path.subList(1, path.size()), node, after))) : g;
    }

    private static void test(ServerPlayer player, String quest, String what) {
        QuestIndex.Quest q = QuestIndex.get().quest(quest);
        String arg = what.contains(":") ? what.substring(what.indexOf(':') + 1) : "";
        if (what.equals("forget")) { QuestEngine.forget(player, quest); return; }
        if (q == null) { message(player, false, "npcs_ld.editor.quests.unknown", quest); return; }
        if (what.equals("take")) QuestEngine.begin(player, q, null);
        else if (what.equals("fail")) QuestEngine.fail(player, quest);
        else if (what.startsWith("step:")) QuestEngine.setStep(player, q, Integer.parseInt(arg));
        else if (what.startsWith("complete:")) {
            QuestIndex.End end = q.ending(arg);
            if (end != null) QuestEngine.complete(player, q, end.node());
        }
    }

    private static JsonObject templates() {
        JsonObject out = new JsonObject();
        new java.util.TreeMap<>(QuestTemplates.get().all()).forEach((id, t) -> out.add(id.toString(), write(QuestTemplates.Template.CODEC, t)));
        return out;
    }

    private static JsonObject npcs(ServerPlayer player) {
        JsonObject out = new JsonObject();
        Placements.get(player.server).all().forEach((uuid, p) -> {
            JsonObject o = new JsonObject();
            o.addProperty("name", p.name().getString());
            p.dialog().ifPresent(d -> o.addProperty("dialog", d.toString()));
            p.reputation().ifPresent(r -> o.addProperty("reputation", r.toString()));
            o.addProperty("x", p.at().pos().getX());
            o.addProperty("y", p.at().pos().getY());
            o.addProperty("z", p.at().pos().getZ());
            o.addProperty("dimension", p.at().dimension().location().toString());
            out.add(uuid.toString(), o);
        });
        return out;
    }
}
