package net.ledok.npcsld.compat.combatroll;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.api.NpcsLdAddon;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.ConditionType;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Combat Roll: counts the rolls a player really makes. Combat Roll's server fires PLAYER_START_ROLLING once per roll
 * it accepts (the client only sends one off cooldown and on the ground), so a key press that didn't roll never counts.
 */
public final class CombatRollCompat implements NpcsLdAddon {
    public static final String MOD_ID = "combat_roll";

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID, path); }

    /** Rolls per player since server start; only growth since a wait_for armed means anything. */
    static final Map<UUID, Long> ROLLS = new ConcurrentHashMap<>();

    /** Wait For only: "roll N times", counted from when the wait starts. */
    public record RollCondition(int amount)
            implements Condition, net.ledok.npcsld.dialog.condition.CountingCondition,
                       net.ledok.npcsld.dialog.condition.WaitOnlyCondition {
        public static final MapCodec<RollCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(RollCondition::amount)
        ).apply(i, RollCondition::new));

        @Override public ConditionType<?> type() { return ROLL; }

        @Override public long count(DialogContext ctx) { return ROLLS.getOrDefault(ctx.player().getUUID(), 0L); }

        @Override public boolean test(DialogContext ctx) { return false; }
    }

    public static final ConditionType<RollCondition> ROLL = new ConditionType<>(RollCondition.CODEC);

    @Override
    public void register() {
        ConditionTypes.REGISTRY.register(id("roll"), ROLL);
        net.combat_roll.api.event.ServerSideRollEvents.PLAYER_START_ROLLING.register(
                (player, velocity) -> ROLLS.merge(player.getUUID(), 1L, Long::sum));
        net.ledok.npcsld.api.ServerEvents.SERVER_STOPPED.add(ROLLS::clear);
    }
}
