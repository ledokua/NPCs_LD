package net.ledok.npcsld.fabric.compat.economy;

import net.ledok.npcsld.util.Codecs;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.ledok.economy_ld.api.EconomyEvents;
import net.ledok.economy_ld.manager.EconomyManager;
import net.ledok.npcsld.api.NpcsLdAddon;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.action.ActionType;
import net.ledok.npcsld.dialog.action.ActionTypes;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.ConditionType;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.ledok.npcsld.dialog.condition.ItemCondition;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Economy_LD: balance conditions and actions, and a wait_for that sees the player buy from a shop.
 * The economy is database-backed and asynchronous, so conditions read a server-side cache: refreshed on
 * join, after every dialog balance action, on every purchase, and by each test — a wait_for converges
 * within a poll or two, and a Condition node sees the last known value.
 */
public final class EconomyLdCompat implements NpcsLdAddon {
    public static final String MOD_ID = "economy_ld";

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID, path); }

    /** Last balance the database reported per player; refreshed asynchronously, never blocked on. */
    static final Map<UUID, Long> BALANCE = new ConcurrentHashMap<>();
    /** Items bought from shops since server start, per item id plus a running total under {@link #ANY}. */
    static final Map<UUID, Map<String, Long>> BOUGHT = new ConcurrentHashMap<>();
    static final String ANY = "*";

    static void refreshBalance(ServerPlayer player) {
        EconomyManager.getInstance().getBalance(player.getUUID(), player.getName().getString())
                .whenComplete((bal, err) -> { if (err == null && bal != null) BALANCE.put(player.getUUID(), bal); });
    }

    // ---------------------------------------------------------------- conditions

    /**
     * Balance within a band: at least {@code min}, at most {@code max}. Like every other band condition,
     * {@code max} is unbounded when omitted, so {@code "max": 0} really means "at most 0".
     */
    public record BalanceCondition(long min, long max) implements Condition {
        public static final MapCodec<BalanceCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.LONG.optionalFieldOf("min", 0L).forGetter(BalanceCondition::min),
                Codec.LONG.optionalFieldOf("max", Long.MAX_VALUE).forGetter(BalanceCondition::max)
        ).apply(i, BalanceCondition::new));
        @Override public ConditionType<?> type() { return BALANCE_COND; }
        @Override public boolean test(DialogContext ctx) {
            refreshBalance(ctx.player());
            Long b = BALANCE.get(ctx.player().getUUID());
            return b != null && b >= min && b <= max;
        }
    }

    /**
     * The player bought {@code amount} items from any shop — all items, or one item / {@code #tag}.
     * Fed by Economy's purchase event, so it is wait_for-only ("buy something from my shop, then
     * we'll talk"): there is no lifetime purchase total to compare against.
     */
    public record BoughtCondition(Optional<Either<TagKey<Item>, Holder<Item>>> item, int amount)
            implements Condition, net.ledok.npcsld.dialog.condition.CountingCondition,
                       net.ledok.npcsld.dialog.condition.WaitOnlyCondition {
        public static final MapCodec<BoughtCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ItemCondition.ITEM_OR_TAG.optionalFieldOf("item").forGetter(BoughtCondition::item),
                Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(BoughtCondition::amount)
        ).apply(i, BoughtCondition::new));

        /** "" for anything, else the id / #tag string the editor shows. */
        public String itemString() {
            return item.map(e -> e.map(t -> "#" + t.location(),
                    h -> BuiltInRegistries.ITEM.getKey(h.value()).toString())).orElse("");
        }

        @Override public ConditionType<?> type() { return BOUGHT_COND; }

        @Override
        public long count(DialogContext ctx) {
            Map<String, Long> m = BOUGHT.get(ctx.player().getUUID());
            if (m == null) return 0;
            if (item.isEmpty()) return m.getOrDefault(ANY, 0L);
            return item.get().map(
                    tag -> {
                        long sum = 0;
                        for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(tag)) {
                            sum += m.getOrDefault(BuiltInRegistries.ITEM.getKey(h.value()).toString(), 0L);
                        }
                        return sum;
                    },
                    h -> m.getOrDefault(BuiltInRegistries.ITEM.getKey(h.value()).toString(), 0L));
        }

        @Override public boolean test(DialogContext ctx) { return false; }
    }

    // ---------------------------------------------------------------- action

    public enum Op {
        GIVE, TAKE, SET;
        public static final Codec<Op> CODEC = Codecs.lowercaseEnum(Op.class);
    }

    /**
     * Changes the player's balance. Asynchronous and fire-and-forget; a take with insufficient funds
     * does nothing, so gate the paid branch behind a balance condition instead of relying on the take.
     */
    public record BalanceAction(Op op, long amount) implements Action {
        public static final MapCodec<BalanceAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Op.CODEC.optionalFieldOf("op", Op.GIVE).forGetter(BalanceAction::op),
                Codec.LONG.fieldOf("amount").forGetter(BalanceAction::amount)
        ).apply(i, BalanceAction::new));
        @Override public ActionType<?> type() { return BALANCE_ACTION; }
        @Override public void describeReward(java.util.List<net.minecraft.world.item.ItemStack> items, java.util.List<net.minecraft.network.chat.Component> notes) {
            if (op == Op.GIVE && amount > 0) notes.add(net.minecraft.network.chat.Component.translatable("npcs_ld.quest.reward.money", amount));
        }
        @Override public void execute(DialogContext ctx) {
            ServerPlayer player = ctx.player();
            UUID uuid = player.getUUID();
            String name = player.getName().getString();
            EconomyManager mgr = EconomyManager.getInstance();
            java.util.concurrent.CompletableFuture<?> done = switch (op) {
                case GIVE -> mgr.give(uuid, name, amount);
                case TAKE -> mgr.take(uuid, name, amount);
                case SET -> mgr.set(uuid, name, Math.max(0, amount));
            };
            done.whenComplete((r, e) -> { if (e == null) refreshBalance(player); });
        }
    }

    // ---------------------------------------------------------------- registration

    public static final ConditionType<BalanceCondition> BALANCE_COND = new ConditionType<>(BalanceCondition.CODEC);
    public static final ConditionType<BoughtCondition> BOUGHT_COND = new ConditionType<>(BoughtCondition.CODEC);
    public static final ActionType<BalanceAction> BALANCE_ACTION = new ActionType<>(BalanceAction.CODEC);

    @Override
    public void register() {
        ConditionTypes.REGISTRY.register(id("balance"), BALANCE_COND);
        ConditionTypes.REGISTRY.register(id("bought"), BOUGHT_COND);
        ActionTypes.REGISTRY.register(id("balance"), BALANCE_ACTION);

        EconomyEvents.PURCHASE.add((player, shopId, adminShop, stack, count, price) -> {
            Map<String, Long> m = BOUGHT.computeIfAbsent(player.getUUID(), u -> new ConcurrentHashMap<>());
            m.merge(ANY, count, Long::sum);
            m.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), count, Long::sum);
            refreshBalance(player); // the purchase just changed it
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> refreshBalance(handler.getPlayer()));
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> { BALANCE.clear(); BOUGHT.clear(); });
    }
}
