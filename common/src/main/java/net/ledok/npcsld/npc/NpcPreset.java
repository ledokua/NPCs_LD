package net.ledok.npcsld.npc;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogGraph;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.Optional;

/**
 * A shareable one-file bundle: NPC data plus every dialog it uses (its own dialog and anything reached through
 * {@code open_dialog} actions), keyed by dialog id. On import the dialogs are written to the local folders and
 * the NPC's pointer follows.
 */
public record NpcPreset(NpcData npc, Map<ResourceLocation, DialogGraph> dialogs, Optional<String> comment) {
    public static final Codec<NpcPreset> CODEC = RecordCodecBuilder.create(i -> i.group(
            NpcData.CODEC.fieldOf("npc").forGetter(NpcPreset::npc),
            Codec.unboundedMap(ResourceLocation.CODEC, DialogGraph.CODEC).optionalFieldOf("dialogs", Map.of()).forGetter(NpcPreset::dialogs),
            Codec.STRING.optionalFieldOf("comment").forGetter(NpcPreset::comment)
    ).apply(i, NpcPreset::new));
}
