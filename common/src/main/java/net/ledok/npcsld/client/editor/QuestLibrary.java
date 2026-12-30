package net.ledok.npcsld.client.editor;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.node.QuestEndNode;
import net.ledok.npcsld.dialog.node.QuestNode;
import net.ledok.npcsld.dialog.node.QuestStartNode;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.QuestEditorPayloads;
import net.ledok.npcsld.quest.QuestSettings;
import net.ledok.npcsld.quest.QuestTemplates;
import net.ledok.npcsld.reputation.Reputation;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * What the editor knows of quests and reputation beyond the open dialog, as the server last told it. Feeds the pickers
 * ({@code @quests}, {@code @reputations}…) and the {@link QuestStudioScreen}.
 */
public final class QuestLibrary {
    private QuestLibrary() {}

    public record Rep(Reputation definition, boolean writable, List<String> problems) {}
    public record Npc(String name, Optional<String> dialog, Optional<String> reputation, int x, int y, int z, String dimension) {}
    /** A place in some dialog. */
    public record Place(ResourceLocation dialog, List<String> path, String node) {
        static Place of(JsonObject o) {
            return new Place(ResourceLocation.parse(o.get("dialog").getAsString()), strings(o, "path"), o.get("node").getAsString());
        }
    }

    private static Map<String, JsonObject> quests = Map.of();
    private static List<String> problems = List.of();
    private static Map<String, Rep> reputations = Map.of();
    private static Map<String, Npc> npcs = Map.of();
    private static Map<String, QuestTemplates.Template> templates = Map.of();
    private static QuestSettings settings = QuestSettings.DEFAULT;

    /** Whoever shows any of it now. */
    private static @Nullable Runnable listener;
    /** Where the next editor to open should look. */
    private static @Nullable Place focus;

    public static Map<String, JsonObject> quests() { return quests; }
    public static List<String> problems() { return problems; }
    public static Map<String, Rep> reputations() { return reputations; }
    public static Map<String, Npc> npcs() { return npcs; }
    public static Map<String, QuestTemplates.Template> templates() { return templates; }
    public static QuestSettings settings() { return settings; }

    static void listen(@Nullable Runnable r) { listener = r; }

    // ---------------------------------------------------------------- asking

    public static void ask(String what) { ask(what, "", ""); }

    public static void ask(String what, String id, String json) {
        DialogNetwork.INSTANCE.sendToServer(new QuestEditorPayloads.Ask(what, id, json));
    }

    /** Everything the pickers offer, afresh. */
    public static void refresh() {
        for (String what : List.of("quests", "reputations", "npcs", "templates", "settings")) ask(what);
    }

    /** Long answers come in parts; what has come of each. */
    private static final Map<String, StringBuilder> PARTS = new HashMap<>();

    public static void handle(QuestEditorPayloads.Answer answer) {
        try {
            StringBuilder all = PARTS.computeIfAbsent(answer.what(), k -> new StringBuilder());
            if (answer.first()) all.setLength(0);
            all.append(answer.json());
            if (!answer.last()) return;
            PARTS.remove(answer.what());
            JsonElement parsed = JsonParser.parseString(all.toString());
            JsonObject o = parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
            switch (answer.what()) {
                case "quests" -> {
                    Map<String, JsonObject> next = new LinkedHashMap<>();
                    o.getAsJsonObject("quests").entrySet().forEach(e -> next.put(e.getKey(), e.getValue().getAsJsonObject()));
                    quests = next;
                    problems = strings(o, "problems");
                }
                case "reputations" -> {
                    Map<String, Rep> next = new LinkedHashMap<>();
                    for (var e : o.entrySet()) {
                        JsonObject r = e.getValue().getAsJsonObject();
                        Reputation.CODEC.parse(DialogManager.ops(), r.get("definition")).result().ifPresent(d ->
                                next.put(e.getKey(), new Rep(d, r.get("writable").getAsBoolean(), strings(r, "problems"))));
                    }
                    reputations = next;
                }
                case "npcs" -> {
                    Map<String, Npc> next = new LinkedHashMap<>();
                    for (var e : o.entrySet()) {
                        JsonObject n = e.getValue().getAsJsonObject();
                        next.put(e.getKey(), new Npc(n.get("name").getAsString(), string(n, "dialog"), string(n, "reputation"),
                                n.get("x").getAsInt(), n.get("y").getAsInt(), n.get("z").getAsInt(), n.get("dimension").getAsString()));
                    }
                    npcs = next;
                }
                case "templates" -> {
                    Map<String, QuestTemplates.Template> next = new LinkedHashMap<>();
                    for (var e : o.entrySet()) {
                        QuestTemplates.Template.CODEC.parse(DialogManager.ops(), e.getValue()).result().ifPresent(t -> next.put(e.getKey(), t));
                    }
                    templates = next;
                }
                case "settings" -> settings = QuestSettings.CODEC.parse(DialogManager.ops(), o).result().orElse(QuestSettings.DEFAULT);
                case "message" -> { message(o.get("ok").getAsBoolean(), Component.translatable(o.get("key").getAsString(), o.get("arg").getAsString())); return; }
                case "open" -> { QuestStudioScreen.open(Minecraft.getInstance().screen, string(o, "tab").orElse("")); return; }
                default -> { return; }
            }
        } catch (RuntimeException e) {
            NpcsLd.LOGGER.warn("Could not read the server's answer about {}", answer.what(), e);
            return;
        }
        if (listener != null) listener.run();
    }

    private static void message(boolean ok, Component text) {
        var screen = Minecraft.getInstance().screen;
        if (screen instanceof QuestStudioScreen s) s.say(ok, text);
        else if (screen instanceof GraphEditorScreen g) g.say(ok, text);
        else if (Minecraft.getInstance().player != null) Minecraft.getInstance().player.displayClientMessage(text, false);
    }

    static Optional<String> string(JsonObject o, String key) {
        return o.has(key) ? Optional.of(o.get(key).getAsString()) : Optional.empty();
    }

    static List<String> strings(JsonObject o, String key) {
        List<String> out = new ArrayList<>();
        if (o.has(key)) o.getAsJsonArray(key).forEach(e -> out.add(e.getAsString()));
        return out;
    }

    static List<JsonObject> objects(JsonObject o, String key) {
        List<JsonObject> out = new ArrayList<>();
        if (o.has(key)) o.getAsJsonArray(key).forEach(e -> out.add(e.getAsJsonObject()));
        return out;
    }

    // ---------------------------------------------------------------- going to a node

    static void focusNext(Place place) { focus = place; }

    static Optional<Place> takeFocus(ResourceLocation dialog) {
        Place p = focus;
        focus = null;
        return Optional.ofNullable(p).filter(x -> x.dialog().equals(dialog));
    }

    private static @Nullable ResourceLocation insertInto;
    private static String insertAs = "";

    /** The next opening of this dialog offers the ready quests, to be put in under this name. */
    static void insertNext(ResourceLocation dialog, String quest) { insertInto = dialog; insertAs = quest; }

    static Optional<String> takeInsert(ResourceLocation dialog) {
        Optional<String> out = dialog.equals(insertInto) ? Optional.of(insertAs) : Optional.empty();
        insertInto = null;
        return out;
    }

    // ---------------------------------------------------------------- names

    public static String questTitle(String id) {
        JsonObject q = quests.get(id);
        return q == null ? id : string(q, "title").filter(s -> !s.isBlank()).orElse(id);
    }

    public static String reputationTitle(String id) {
        Rep r = reputations.get(id);
        return r == null ? id : r.definition().title().getString();
    }

    public static String npcLabel(String uuid) {
        Npc n = npcs.get(uuid);
        return n == null ? uuid : n.name() + "  (" + n.x() + " " + n.y() + " " + n.z() + ")";
    }

    /** What really changes: the points named, and the shares that friends and rivals of those get. */
    static Map<String, Integer> withTies(JsonObject points) {
        Map<String, Integer> out = new LinkedHashMap<>();
        points.entrySet().forEach(e -> out.merge(e.getKey(), e.getValue().getAsInt(), Integer::sum));
        if (settings.rules().ties()) points.entrySet().forEach(e -> {
            Rep r = reputations.get(e.getKey());
            if (r != null) r.definition().ties().forEach(t -> out.merge(t.reputation().toString(), t.of(e.getValue().getAsInt()), Integer::sum));
        });
        out.values().removeIf(n -> n == 0);
        return out;
    }

    /** The quests in a dialog that need not be saved yet. */
    static List<QuestNode> nodes(DialogGraph g) {
        List<QuestNode> out = new ArrayList<>();
        for (GraphNode n : g.nodes().values()) {
            if (n instanceof QuestNode q) out.add(q);
            else if (n instanceof GroupNode group) out.addAll(nodes(group.graph()));
        }
        return out;
    }

    static {
        SuggestionPicker.register("@quests", () -> {
            TreeSet<String> ids = new TreeSet<>(quests.keySet());
            for (QuestNode n : GraphEditorScreen.openQuestNodes()) ids.add(n.quest());
            return new ArrayList<>(ids);
        }, id -> {
            for (QuestNode n : GraphEditorScreen.openQuestNodes()) {
                if (n instanceof QuestStartNode s && s.quest().equals(id) && !s.about().title().getString().isBlank()) return s.about().title().getString();
            }
            return questTitle(id);
        });
        SuggestionPicker.register("@quest_outcomes", () -> {
            TreeSet<String> out = new TreeSet<>();
            quests.values().forEach(q -> objects(q, "ends").forEach(e -> string(e, "outcome").ifPresent(out::add)));
            for (QuestNode n : GraphEditorScreen.openQuestNodes()) if (n instanceof QuestEndNode e) out.add(e.outcome());
            return new ArrayList<>(out);
        });
        SuggestionPicker.register("@quest_branches", () -> {
            TreeSet<String> out = new TreeSet<>();
            quests.values().forEach(q -> string(q, "branch").filter(s -> !s.isBlank()).ifPresent(out::add));
            return new ArrayList<>(out);
        });
        SuggestionPicker.register("@reputations", () -> new ArrayList<>(reputations.keySet()), QuestLibrary::reputationTitle);
        SuggestionPicker.register("@reputation_levels", () -> {
            Map<String, String> out = levels();
            return new ArrayList<>(out.keySet());
        }, id -> levels().get(id));
        SuggestionPicker.register("@quest_npcs", () -> new ArrayList<>(npcs.keySet()), QuestLibrary::npcLabel);
    }

    /** Level id → name, over all reputations. */
    private static Map<String, String> levels() {
        Map<String, String> out = new LinkedHashMap<>();
        Reputation.DEFAULT_LEVELS.forEach(l -> out.put(l.id(), l.title().getString()));
        reputations.values().forEach(r -> r.definition().levels().forEach(l -> out.putIfAbsent(l.id(), l.title().getString())));
        return out;
    }

    /** Named so that whoever offers a picker first has the sources registered. */
    static void init() {}
}
