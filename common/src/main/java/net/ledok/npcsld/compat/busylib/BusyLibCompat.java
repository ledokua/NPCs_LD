package net.ledok.npcsld.compat.busylib;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.busylib.BusyState;
import net.ledok.npcsld.api.NpcsLdAddon;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.ConditionType;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * BusyLib: gate dialog on the player's busy state — in a duel, a dungeon, a queue, whatever another mod
 * declared. Unlike the loader-specific integrations this lives in common, because BusyLib is MultiLoader
 * too; the same class serves Fabric and NeoForge. Loaded only when the mod is present — nothing outside
 * this package names a BusyLib type. Only the UUID-based BusyState methods are called, so no Minecraft
 * types cross the boundary.
 */
public final class BusyLibCompat implements NpcsLdAddon {
    public static final String MOD_ID = "busylib";

    /**
     * With no reason: "is the player busy at all". With one: "is the player busy for exactly this reason"
     * (reasons are ids like {@code duels_ld:duel}; unrelated reasons don't affect the answer).
     * {@code busy=false} inverts either question.
     */
    public record BusyCondition(boolean busy, Optional<String> reason) implements Condition {
        public static final MapCodec<BusyCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.BOOL.optionalFieldOf("busy", true).forGetter(BusyCondition::busy),
                Codec.STRING.optionalFieldOf("reason").forGetter(BusyCondition::reason)
        ).apply(i, BusyCondition::new));

        @Override public ConditionType<?> type() { return BUSY; }

        @Override public boolean test(DialogContext ctx) {
            if (!(ctx.player() instanceof ServerPlayer p)) return false;
            boolean state = reason.isPresent()
                    ? BusyState.getReasons(p.getUUID()).contains(reason.get())
                    : BusyState.isBusy(p.getUUID());
            return state == busy;
        }
    }

    public static final ConditionType<BusyCondition> BUSY = new ConditionType<>(BusyCondition.CODEC);

    @Override
    public void register() {
        ConditionTypes.register(ResourceLocation.fromNamespaceAndPath(MOD_ID, "busy"), BUSY);
    }
}
