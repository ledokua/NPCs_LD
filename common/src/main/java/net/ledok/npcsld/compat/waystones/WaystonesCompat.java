package net.ledok.npcsld.compat.waystones;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.blay09.mods.balm.api.Balm;
import net.blay09.mods.waystones.api.Waystone;
import net.blay09.mods.waystones.api.WaystoneVisibility;
import net.blay09.mods.waystones.api.WaystonesAPI;
import net.blay09.mods.waystones.api.event.WaystoneTeleportEvent;
import net.ledok.npcsld.api.NpcsLdAddon;
import net.ledok.npcsld.api.ServerEvents;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.action.ActionType;
import net.ledok.npcsld.dialog.action.ActionTypes;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.ConditionType;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.ledok.npcsld.dialog.condition.CountingCondition;
import net.ledok.npcsld.dialog.condition.WaitOnlyCondition;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Waystones: conditions on which waystones the player has activated, actions that activate, forget, or
 * teleport to one. Waystones are referenced by their player-given name (case-insensitive), or, where
 * players may have given theirs the same one, by position ({@code "120 64 -8"}) or UUID. All conditions work behind a wait_for
 * ("go touch the village waystone"); the teleport counter is wait_for-only, like all event-fed counters.
 */
public final class WaystonesCompat implements NpcsLdAddon {
    public static final String MOD_ID = "waystones";

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID, path); }

    private static final Pattern POSITION = Pattern.compile("(-?\\d{1,9})[ ,]+(-?\\d{1,9})[ ,]+(-?\\d{1,9})");

    /** What a dialog can call a waystone by. */
    record Names(String name, UUID id, BlockPos pos) {
        static Names of(Waystone w) { return new Names(w.getName().getString().trim(), w.getWaystoneUid(), w.getPos().immutable()); }

        boolean match(String want) {
            if (name.equalsIgnoreCase(want) || id.toString().equalsIgnoreCase(want)) return true;
            Matcher at = POSITION.matcher(want);
            if (!at.matches()) return false;
            BlockPos p = new BlockPos(Integer.parseInt(at.group(1)), Integer.parseInt(at.group(2)), Integer.parseInt(at.group(3)));
            return p.equals(pos) || p.equals(pos.above()); // two blocks tall, and either may be looked at
        }
    }

    /**
     * The waystone a dialog means. Of several with that name: one known to all before one that belongs to nobody, these
     * before a player's own, and then the one nearest to where the conversation is.
     */
    static Optional<Waystone> find(ServerPlayer player, String name) {
        String want = name.trim();
        if (want.isEmpty()) return Optional.empty();
        return WaystonesAPI.getAllWaystones(player.server).filter(w -> Names.of(w).match(want)).min(
                Comparator.<Waystone>comparingInt(w -> w.getVisibility() == WaystoneVisibility.GLOBAL ? 0 : w.hasOwner() ? 2 : 1)
                        .thenComparingInt(w -> w.getDimension().equals(player.level().dimension()) ? 0 : 1)
                        .thenComparingDouble(w -> w.getPos().distSqr(player.blockPosition())));
    }

    // ---------------------------------------------------------------- conditions

    /** The player has activated a waystone with this name — or any waystone at all, with a blank name. */
    public record ActivatedCondition(String name) implements Condition {
        public static final MapCodec<ActivatedCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.optionalFieldOf("name", "").forGetter(ActivatedCondition::name)
        ).apply(i, ActivatedCondition::new));
        @Override public ConditionType<?> type() { return ACTIVATED; }
        @Override public boolean test(DialogContext ctx) {
            var known = WaystonesAPI.getActivatedWaystones(ctx.player());
            String want = name.trim();
            if (want.isEmpty()) return !known.isEmpty();
            return known.stream().anyMatch(w -> Names.of(w).match(want));
        }
    }

    /**
     * How many waystones the player has activated. A counting condition: behind a wait_for it means
     * "activate {@code amount} MORE waystones from now"; in a Condition node, the absolute total.
     */
    public record ActivatedCountCondition(int amount)
            implements Condition, CountingCondition {
        public static final MapCodec<ActivatedCountCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(ActivatedCountCondition::amount)
        ).apply(i, ActivatedCountCondition::new));
        @Override public ConditionType<?> type() { return ACTIVATED_COUNT; }
        @Override public long count(DialogContext ctx) { return WaystonesAPI.getActivatedWaystones(ctx.player()).size(); }
        @Override public boolean test(DialogContext ctx) { return count(ctx) >= amount; }
    }

    // ---------------------------------------------------------------- teleport counting

    /**
     * Waystone teleports per player per target waystone, fed by Waystones'
     * {@link WaystoneTeleportEvent.Post} — one firing per successful teleport, whatever started it
     * (touching a waystone, warp scroll, or even this compat's own warp action). In memory since
     * server start, not persisted: only growth since a wait_for armed is well-defined, so the
     * condition is wait_for-only.
     */
    static final Map<UUID, Map<Names, Long>> TELEPORTS = new ConcurrentHashMap<>();

    /**
     * {@code amount} teleports to the named waystone (or to any waystone, with a blank name), counted
     * from when the wait_for arms. Wait_for-only: a counting condition's wait polls {@code count()}
     * growth and never calls {@code test}, which stays false so the condition is inert anywhere else.
     */
    public record TeleportedCondition(String name, int amount)
            implements Condition, CountingCondition, WaitOnlyCondition {
        public static final MapCodec<TeleportedCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.optionalFieldOf("name", "").forGetter(TeleportedCondition::name),
                Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(TeleportedCondition::amount)
        ).apply(i, TeleportedCondition::new));

        @Override public ConditionType<?> type() { return TELEPORTED; }

        @Override
        public long count(DialogContext ctx) {
            var counts = TELEPORTS.get(ctx.player().getUUID());
            if (counts == null) return 0;
            String want = name.trim();
            return counts.entrySet().stream().filter(e -> want.isEmpty() || e.getKey().match(want)).mapToLong(Map.Entry::getValue).sum();
        }

        @Override public boolean test(DialogContext ctx) { return false; }
    }

    // ---------------------------------------------------------------- actions

    /** Teaches the player a waystone (as if they touched it) — or makes them forget it. */
    public record ActivateAction(String name, boolean activate) implements Action {
        public static final MapCodec<ActivateAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("name").forGetter(ActivateAction::name),
                Codec.BOOL.optionalFieldOf("activate", true).forGetter(ActivateAction::activate)
        ).apply(i, ActivateAction::new));
        @Override public ActionType<?> type() { return ACTIVATE; }
        @Override public void execute(DialogContext ctx) {
            find(ctx.player(), name).ifPresent(w -> {
                if (activate) WaystonesAPI.activateWaystone(ctx.player(), w);
                else WaystonesAPI.deactivateWaystone(ctx.player(), w);
            });
        }
    }

    /**
     * Sends the player to a waystone. {@code free} skips Waystones' warp costs (xp, scrolls) — the NPC
     * is doing the sending; unchecked it charges and can refuse like a normal warp.
     */
    public record WarpAction(String name, boolean free) implements Action {
        public static final MapCodec<WarpAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("name").forGetter(WarpAction::name),
                Codec.BOOL.optionalFieldOf("free", true).forGetter(WarpAction::free)
        ).apply(i, WarpAction::new));
        @Override public ActionType<?> type() { return WARP; }
        @Override public void execute(DialogContext ctx) {
            find(ctx.player(), name).ifPresent(w ->
                    WaystonesAPI.createUncheckedDefaultTeleportContext(ctx.player(), w, c -> {}).ifLeft(context -> {
                        if (free) WaystonesAPI.forceTeleportAsync(context);
                        else WaystonesAPI.tryTeleportAsync(context);
                    }));
        }
    }

    // ---------------------------------------------------------------- registration

    public static final ConditionType<ActivatedCondition> ACTIVATED = new ConditionType<>(ActivatedCondition.CODEC);
    public static final ConditionType<ActivatedCountCondition> ACTIVATED_COUNT = new ConditionType<>(ActivatedCountCondition.CODEC);
    public static final ConditionType<TeleportedCondition> TELEPORTED = new ConditionType<>(TeleportedCondition.CODEC);
    public static final ActionType<ActivateAction> ACTIVATE = new ActionType<>(ActivateAction.CODEC);
    public static final ActionType<WarpAction> WARP = new ActionType<>(WarpAction.CODEC);

    @Override
    public void register() {
        ConditionTypes.REGISTRY.register(id("activated"), ACTIVATED);
        ConditionTypes.REGISTRY.register(id("activated_count"), ACTIVATED_COUNT);
        ConditionTypes.REGISTRY.register(id("teleported"), TELEPORTED);
        ActionTypes.REGISTRY.register(id("activate"), ACTIVATE);
        ActionTypes.REGISTRY.register(id("warp"), WARP);

        // Post fires server-side only, once per successful teleport; every teleported player gets
        // credit under the target waystone's name (a passenger who warped along counts for himself).
        Balm.getEvents().onEvent(WaystoneTeleportEvent.Post.class, event -> {
            Names target = Names.of(event.getContext().getTargetWaystone());
            for (var entity : event.getTeleportedEntities()) {
                if (entity instanceof ServerPlayer player) {
                    TELEPORTS.computeIfAbsent(player.getUUID(), u -> new ConcurrentHashMap<>())
                            .merge(target, 1L, Long::sum);
                }
            }
        });
        ServerEvents.SERVER_STOPPED.add(TELEPORTS::clear);
    }
}
