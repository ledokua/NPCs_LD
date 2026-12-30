package net.ledok.npcsld.quest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.util.LocalFiles;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Pieces of dialog the editor puts into the open graph: whole quests ready to be renamed and filled in. They come from
 * {@code data/<ns>/quest_templates/*.json}, and from {@code config/npcs_ld/quest_templates}, where the editor saves an
 * author's own ones.
 */
public final class QuestTemplates extends SimpleJsonResourceReloadListener {
    public static final String FOLDER = "quest_templates";
    private static final QuestTemplates INSTANCE = new QuestTemplates();

    /**
     * @param quest the quest id used in the graph, replaced by the author's own when the template is put in; empty when it
     *              has none to replace
     */
    public record Template(Component title, Component description, String quest, DialogGraph graph) {
        public static final Codec<Template> CODEC = RecordCodecBuilder.create(i -> i.group(
                ComponentSerialization.CODEC.fieldOf("title").forGetter(Template::title),
                ComponentSerialization.CODEC.optionalFieldOf("description", Component.empty()).forGetter(Template::description),
                Codec.STRING.optionalFieldOf("quest", "").forGetter(Template::quest),
                DialogGraph.CODEC.fieldOf("graph").forGetter(Template::graph)
        ).apply(i, Template::new));
    }

    /** The same dialog with one quest called something else, wherever nodes, conditions, actions and flags name it. */
    public static DialogGraph withQuest(DialogGraph graph, String from, String to) {
        if (from.isEmpty() || from.equals(to)) return graph;
        JsonElement json = DialogGraph.CODEC.encodeStart(DialogManager.ops(), graph).getOrThrow();
        rename(json, from, to);
        return DialogGraph.CODEC.parse(DialogManager.ops(), json).getOrThrow();
    }

    private static void rename(JsonElement json, String from, String to) {
        if (json instanceof JsonArray a) a.forEach(e -> rename(e, from, to));
        if (!(json instanceof JsonObject o)) return;
        boolean flag = is(o.get("type"), "npcs_ld:flag");
        for (String key : java.util.List.copyOf(o.keySet())) {
            JsonElement v = o.get(key);
            if (is(v, from) && (key.equals("quest") || flag && key.equals("key"))) o.addProperty(key, to);
            else if ((key.equals("after") || key.equals("closes")) && v instanceof JsonArray list) {
                for (int i = 0; i < list.size(); i++) if (is(list.get(i), from)) list.set(i, new JsonPrimitive(to));
            } else rename(v, from, to);
        }
    }

    private static boolean is(JsonElement e, String s) {
        return e instanceof JsonPrimitive p && p.isString() && p.getAsString().equals(s);
    }

    private Map<ResourceLocation, JsonElement> datapack = Map.of();
    private Map<ResourceLocation, Template> all = Map.of();
    private @Nullable Path dir;

    private QuestTemplates() { super(DialogManager.GSON, FOLDER); }

    public static QuestTemplates get() { return INSTANCE; }

    public void setLocalPath(@Nullable Path configDir) {
        dir = configDir == null ? null : configDir.resolve(NpcsLd.MOD_ID).resolve(FOLDER);
    }

    public Map<ResourceLocation, Template> all() { return all; }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        datapack = new LinkedHashMap<>(files);
        reloadLocal();
    }

    public void reloadLocal() {
        Map<ResourceLocation, Template> next = new LinkedHashMap<>();
        datapack.forEach((id, json) -> parseInto(next, id, json));
        LocalFiles.scanJson(dir, true).forEach((name, file) -> {
            ResourceLocation id = ResourceLocation.tryBuild(DialogManager.CONFIG_NAMESPACE, name.toLowerCase(Locale.ROOT));
            if (id == null) NpcsLd.LOGGER.warn("Skipping quest template with invalid name: {}", file);
            else LocalFiles.readLenient(file).ifPresent(json -> parseInto(next, id, json));
        });
        all = Collections.unmodifiableMap(next);
    }

    private static void parseInto(Map<ResourceLocation, Template> into, ResourceLocation id, JsonElement json) {
        Template.CODEC.parse(DialogManager.ops(), json)
                .resultOrPartial(err -> NpcsLd.LOGGER.error("Failed to parse quest template {}: {}", id, err))
                .ifPresent(t -> into.put(id, t));
    }

    /** Only {@code config:} ones are the author's to write. */
    public void saveLocal(ResourceLocation id, Template template) throws IOException {
        if (dir == null || !id.getNamespace().equals(DialogManager.CONFIG_NAMESPACE)) throw new IOException("Templates are saved under config: only");
        Path file = dir.resolve(id.getPath() + ".json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, DialogManager.GSON.toJson(Template.CODEC.encodeStart(DialogManager.ops(), template).getOrThrow()), StandardCharsets.UTF_8);
        reloadLocal();
    }

    public boolean deleteLocal(ResourceLocation id) throws IOException {
        if (dir == null || !id.getNamespace().equals(DialogManager.CONFIG_NAMESPACE)) return false;
        boolean deleted = Files.deleteIfExists(dir.resolve(id.getPath() + ".json"));
        if (deleted) reloadLocal();
        return deleted;
    }
}
