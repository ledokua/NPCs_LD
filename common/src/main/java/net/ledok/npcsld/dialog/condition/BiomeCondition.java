package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;

/** True when the player stands in the biome — or in any biome of a tag when written {@code #ns:path}. */
public record BiomeCondition(String biome) implements Condition {
    public static final MapCodec<BiomeCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("biome").forGetter(BiomeCondition::biome)
    ).apply(i, BiomeCondition::new));

    @Override
    public ConditionType<?> type() { return ConditionTypes.BIOME; }

    @Override
    public boolean test(DialogContext ctx) {
        var player = ctx.player();
        var holder = player.serverLevel().getBiome(player.blockPosition());
        if (biome.startsWith("#")) {
            ResourceLocation rl = ResourceLocation.tryParse(biome.substring(1));
            return rl != null && holder.is(TagKey.create(Registries.BIOME, rl));
        }
        ResourceLocation rl = ResourceLocation.tryParse(biome);
        return rl != null && holder.is(rl);
    }
}
