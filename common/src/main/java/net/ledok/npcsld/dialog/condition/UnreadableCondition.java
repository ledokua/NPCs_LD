package net.ledok.npcsld.dialog.condition;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogContext;

/**
 * Stands in for a saved condition nobody here can read, most often because the mod it came from is not installed. It asks
 * for nothing, and is written back just as it was found, so that the mod's return brings it back.
 */
public record UnreadableCondition(Dynamic<?> raw) implements Condition {
    /** Never registered: no file can name it. */
    public static final ConditionType<UnreadableCondition> TYPE = new ConditionType<>(MapCodec.unit(() -> new UnreadableCondition(new Dynamic<>(com.mojang.serialization.JsonOps.INSTANCE))));

    /** {@link Condition#CODEC} for data that outlives the mods it was made with: one odd condition costs only itself. */
    public static final Codec<Condition> KEEPING = new Codec<>() {
        @Override
        public <T> DataResult<Pair<Condition, T>> decode(DynamicOps<T> ops, T input) {
            DataResult<Pair<Condition, T>> read = Condition.CODEC.decode(ops, input);
            if (read.isSuccess()) return read;
            NpcsLd.LOGGER.warn("Keeping a condition that can't be read, {}: {}", input, read.error().orElseThrow().message());
            return DataResult.success(Pair.of(new UnreadableCondition(new Dynamic<>(ops, input)), ops.empty()));
        }

        @Override
        public <T> DataResult<T> encode(Condition c, DynamicOps<T> ops, T prefix) {
            return c instanceof UnreadableCondition u ? DataResult.success(u.raw.convert(ops).getValue()) : Condition.CODEC.encode(c, ops, prefix);
        }
    };

    @Override
    public ConditionType<?> type() { return TYPE; }

    @Override
    public boolean test(DialogContext ctx) { return true; }
}
