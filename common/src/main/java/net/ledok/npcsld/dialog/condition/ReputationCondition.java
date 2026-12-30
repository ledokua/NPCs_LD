package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.reputation.Reputation;
import net.ledok.npcsld.reputation.ReputationManager;
import net.ledok.npcsld.reputation.Reputations;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;

/**
 * What somebody thinks of the player: at least {@code level}, not yet {@code below}, and between {@code min} and
 * {@code max} points; whatever is left out does not matter. Without a {@code reputation} it is the one of the NPC being
 * talked to. A reputation or a level that does not exist never passes.
 */
public record ReputationCondition(Optional<ResourceLocation> reputation, Optional<String> level, Optional<String> below,
                                  Optional<Integer> min, Optional<Integer> max) implements Condition {
    public static final MapCodec<ReputationCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.optionalFieldOf("reputation").forGetter(ReputationCondition::reputation),
            Codec.STRING.optionalFieldOf("level").forGetter(ReputationCondition::level),
            Codec.STRING.optionalFieldOf("below").forGetter(ReputationCondition::below),
            Codec.INT.optionalFieldOf("min").forGetter(ReputationCondition::min),
            Codec.INT.optionalFieldOf("max").forGetter(ReputationCondition::max)
    ).apply(i, ReputationCondition::new));

    public static ReputationCondition atLeast(ResourceLocation reputation, String level) {
        return new ReputationCondition(Optional.of(reputation), Optional.of(level), Optional.empty(), Optional.empty(), Optional.empty());
    }

    @Override
    public ConditionType<?> type() { return ConditionTypes.REPUTATION; }

    @Override
    public boolean test(DialogContext ctx) {
        ResourceLocation id = Reputations.resolve(reputation, ctx).orElse(null);
        Reputation r = id == null ? null : ReputationManager.get().reputation(id);
        return r != null && passes(r, Reputations.points(ctx.player(), id));
    }

    boolean passes(Reputation r, int points) {
        if (min.isPresent() && points < min.get() || max.isPresent() && points > max.get()) return false;
        if (level.isPresent()) {
            Reputation.Level l = r.level(level.get()).orElse(null);
            // The first level takes in everybody below it as well, just as it is shown.
            if (l == null || r.levelIndex(points) < r.levels().indexOf(l)) return false;
        }
        if (below.isPresent()) {
            Reputation.Level l = r.level(below.get()).orElse(null);
            return l != null && r.levelIndex(points) < r.levels().indexOf(l);
        }
        return true;
    }
}
