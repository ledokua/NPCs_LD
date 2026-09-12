package net.ledok.npcsld.npc;

import com.google.gson.JsonElement;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * NPC presets shipped by datapacks and mod jars: {@code data/<ns>/npc_presets/**&#47;*.json} → {@code <ns>:sub/name}.
 * Reloaded by {@code /reload}, like dialogs. Loader glue registers the instance as a server-data listener.
 * <p>
 * These are read-only — {@code /npcs_ld npc export} still writes to the config or world folder, which is
 * also where a preset of the same name would shadow one from here.
 */
public final class NpcPresetManager extends SimpleJsonResourceReloadListener {
    public static final String FOLDER = "npc_presets";
    private static final NpcPresetManager INSTANCE = new NpcPresetManager();

    private Map<ResourceLocation, NpcPreset> presets = Map.of();

    private NpcPresetManager() {
        super(DialogManager.GSON, FOLDER);
    }

    public static NpcPresetManager get() {
        return INSTANCE;
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, NpcPreset> loaded = new LinkedHashMap<>();
        files.forEach((id, json) -> NpcPreset.CODEC.parse(DialogManager.ops(), json)
                .resultOrPartial(err -> NpcsLd.LOGGER.error("Bad NPC preset {}: {}", id, err))
                .ifPresent(preset -> loaded.put(id, preset)));
        presets = Collections.unmodifiableMap(loaded);
        if (!presets.isEmpty()) NpcsLd.LOGGER.info("Loaded {} datapack NPC preset(s)", presets.size());
    }

    public Map<ResourceLocation, NpcPreset> all() {
        return presets;
    }
}
