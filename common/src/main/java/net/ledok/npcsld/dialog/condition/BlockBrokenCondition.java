package net.ledok.npcsld.dialog.condition;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.stats.Stats;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/**
 * The player broke {@code amount} of a block — one block id or a {@code #tag} ({@code #minecraft:logs}),
 * summed over the tag. Read from the vanilla "blocks mined" statistic, so it is poll-friendly: in a
 * wait_for it counts breaks from the moment the wait starts; in a Condition node it is the lifetime total.
 * Creative-mode breaks do not increment the vanilla statistic.
 */
public record BlockBrokenCondition(Either<TagKey<Block>, Holder<Block>> block, int amount)
        implements Condition, CountingCondition {
    /** "minecraft:oak_log" or "#minecraft:logs". */
    public static final Codec<Either<TagKey<Block>, Holder<Block>>> BLOCK_OR_TAG = Codec.STRING.comapFlatMap(
            BlockBrokenCondition::parseOrError,
            e -> e.map(t -> "#" + t.location(), h -> BuiltInRegistries.BLOCK.getKey(h.value()).toString()));

    public static final MapCodec<BlockBrokenCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            BLOCK_OR_TAG.fieldOf("block").forGetter(BlockBrokenCondition::block),
            Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(BlockBrokenCondition::amount)
    ).apply(i, BlockBrokenCondition::new));

    public String blockString() {
        return block.map(t -> "#" + t.location(), h -> BuiltInRegistries.BLOCK.getKey(h.value()).toString());
    }

    public static DataResult<Either<TagKey<Block>, Holder<Block>>> parseOrError(String s) {
        if (s.startsWith("#")) {
            ResourceLocation rl = ResourceLocation.tryParse(s.substring(1));
            return rl == null ? DataResult.error(() -> "Invalid tag id " + s)
                    : DataResult.success(Either.left(TagKey.create(Registries.BLOCK, rl)));
        }
        ResourceLocation rl = ResourceLocation.tryParse(s);
        if (rl == null) return DataResult.error(() -> "Invalid block id " + s);
        return BuiltInRegistries.BLOCK.getOptional(rl)
                .map(b -> DataResult.success(Either.<TagKey<Block>, Holder<Block>>right(BuiltInRegistries.BLOCK.wrapAsHolder(b))))
                .orElseGet(() -> DataResult.error(() -> "Unknown block " + s));
    }

    @Override
    public ConditionType<?> type() { return ConditionTypes.BLOCK_BROKEN; }

    @Override
    public long count(DialogContext ctx) {
        var stats = ctx.player().getStats();
        return block.map(
                tag -> {
                    long sum = 0;
                    for (Holder<Block> h : BuiltInRegistries.BLOCK.getTagOrEmpty(tag)) {
                        sum += stats.getValue(Stats.BLOCK_MINED.get(h.value()));
                    }
                    return sum;
                },
                h -> (long) stats.getValue(Stats.BLOCK_MINED.get(h.value())));
    }

    @Override
    public boolean test(DialogContext ctx) { return count(ctx) >= amount; }
}
