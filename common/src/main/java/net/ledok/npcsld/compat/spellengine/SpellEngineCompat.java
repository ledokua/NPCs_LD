package net.ledok.npcsld.compat.spellengine;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.api.NpcsLdAddon;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.action.ActionType;
import net.ledok.npcsld.dialog.action.ActionTypes;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.ConditionType;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.spell_engine.api.spell.container.SpellContainer;
import net.spell_engine.api.spell.container.SpellContainerHelper;
import net.spell_engine.internals.container.SpellContainerSource;

import java.util.ArrayList;
import java.util.List;

/**
 * Spell Engine: spells live in item containers (weapons, spell books), so "knows spell X" means "has a
 * container with X". Conditions look through the held item, the equipped spell book, or every source;
 * actions write a spell into (or out of) the held item or the book. Attribute checks (Spell Power) are the
 * vanilla {@code attribute value} condition — they are ordinary attributes.
 */
public final class SpellEngineCompat implements NpcsLdAddon {
    public static final String MOD_ID = "spell_engine";
    /**
     * What makes an item "the spell book": Spell Engine tags its slot per loader (Trinkets on Fabric,
     * Curios on NeoForge) with identical contents. A missing tag is simply empty, so checking both is safe.
     */
    static final TagKey<Item> SPELL_BOOK_TRINKETS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("trinkets", "spell/book"));
    static final TagKey<Item> SPELL_BOOK_CURIOS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("curios", "spell_book"));

    static boolean isSpellBook(ItemStack stack) {
        return stack.is(SPELL_BOOK_TRINKETS) || stack.is(SPELL_BOOK_CURIOS);
    }

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID, path); }

    public enum Where {
        ANY, HELD, SPELL_BOOK;
        public static final Codec<Where> CODEC = Codecs.lowercaseEnum(Where.class);
    }

    /** The item stacks a spell can be looked for in, for a scope. Sources come from Spell Engine itself. */
    static List<ItemStack> stacks(Player player, Where where) {
        List<ItemStack> out = new ArrayList<>();
        if (where == Where.HELD) { out.add(player.getMainHandItem()); return out; }
        for (SpellContainerSource.SourcedContainer source : SpellContainerSource.getSpellsOf(player).sources()) {
            ItemStack stack = source.itemStack();
            if (stack == null || stack.isEmpty()) continue;
            if (where == Where.SPELL_BOOK && !isSpellBook(stack)) continue;
            out.add(stack);
        }
        return out;
    }

    static boolean has(ItemStack stack, ResourceLocation spell) {
        SpellContainer c = SpellContainerHelper.containerFromItemStack(stack);
        return c != null && c.isValid() && c.spell_ids().contains(spell.toString());
    }

    // ---------------------------------------------------------------- condition

    public enum Match {
        ANY, ALL, AT_LEAST;
        public static final Codec<Match> CODEC = Codecs.lowercaseEnum(Match.class);
    }

    /** Several spells at once: any of them, all of them, or at least {@code required} of them. */
    public record SpellCondition(List<ResourceLocation> spells, Where where, Match match, int required) implements Condition {
        public static final MapCodec<SpellCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.listOf().optionalFieldOf("spells", List.of()).forGetter(SpellCondition::spells),
                Where.CODEC.optionalFieldOf("where", Where.ANY).forGetter(SpellCondition::where),
                Match.CODEC.optionalFieldOf("match", Match.ANY).forGetter(SpellCondition::match),
                Codec.INT.optionalFieldOf("required", 1).forGetter(SpellCondition::required)
        ).apply(i, SpellCondition::new));
        @Override public ConditionType<?> type() { return HAS_SPELL; }
        @Override public boolean test(DialogContext ctx) {
            if (spells.isEmpty()) return false;
            List<ItemStack> stacks = stacks(ctx.player(), where);
            int found = 0;
            for (ResourceLocation spell : spells) {
                for (ItemStack stack : stacks) if (has(stack, spell)) { found++; break; }
            }
            return switch (match) {
                case ANY -> found > 0;
                case ALL -> found == spells.size();
                case AT_LEAST -> found >= Math.max(1, required);
            };
        }
    }

    /**
     * How many distinct spells the player has in scope. A counting condition: behind a wait_for it means
     * "bind {@code amount} MORE spells from now" (the count is snapshotted when the wait arms) — the
     * spell-binding tutorial's "now bind your first spell" step, correct even for veterans with full
     * books. In a plain Condition node it is the absolute total ("knows at least N spells").
     */
    public record SpellCountCondition(Where where, int amount)
            implements Condition, net.ledok.npcsld.dialog.condition.CountingCondition {
        public static final MapCodec<SpellCountCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Where.CODEC.optionalFieldOf("where", Where.ANY).forGetter(SpellCountCondition::where),
                Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(SpellCountCondition::amount)
        ).apply(i, SpellCountCondition::new));

        @Override public ConditionType<?> type() { return SPELL_COUNT; }

        @Override
        public long count(DialogContext ctx) {
            java.util.Set<String> ids = new java.util.HashSet<>();
            for (ItemStack stack : stacks(ctx.player(), where)) {
                SpellContainer c = SpellContainerHelper.containerFromItemStack(stack);
                if (c != null && c.isValid()) ids.addAll(c.spell_ids());
            }
            return ids.size();
        }

        @Override public boolean test(DialogContext ctx) { return count(ctx) >= amount; }
    }

    // ---------------------------------------------------------------- cast counting

    /**
     * Completed casts per player per spell id, fed by Spell Engine's SPELL_CAST event (one firing per
     * finished cast — a channel counts when released). In memory since server start, not persisted:
     * only growth since a wait_for armed is well-defined, so the condition is wait_for-only.
     */
    static final java.util.Map<java.util.UUID, java.util.Map<String, Long>> CASTS = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * {@code amount} casts of any listed spell (or of any spell at all, with an empty list), counted
     * from when the wait_for arms. Wait_for-only: a counting condition's wait polls {@code count()}
     * growth and never calls {@code test}, which stays false so the condition is inert anywhere else.
     */
    public record CastSpellCondition(List<ResourceLocation> spells, int amount)
            implements Condition, net.ledok.npcsld.dialog.condition.CountingCondition,
                       net.ledok.npcsld.dialog.condition.WaitOnlyCondition {
        public static final MapCodec<CastSpellCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.listOf().optionalFieldOf("spells", List.of()).forGetter(CastSpellCondition::spells),
                Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(CastSpellCondition::amount)
        ).apply(i, CastSpellCondition::new));

        @Override public ConditionType<?> type() { return CAST_SPELL; }

        @Override
        public long count(DialogContext ctx) {
            var counts = CASTS.get(ctx.player().getUUID());
            if (counts == null) return 0;
            if (spells.isEmpty()) return counts.values().stream().mapToLong(Long::longValue).sum();
            long sum = 0;
            for (ResourceLocation spell : spells) sum += counts.getOrDefault(spell.toString(), 0L);
            return sum;
        }

        @Override public boolean test(DialogContext ctx) { return false; }
    }

    // ---------------------------------------------------------------- bind counting

    /** One bind at the Spell Binding Table: the spell, the pool it was offered from, whether it filled the pool. */
    record Bind(String spell, String pool, boolean complete) {}

    /**
     * Binds per player, fed by Spell Engine's SPELL_BOUND event (1.10.7+). Same lifetime rules as
     * {@link #CASTS}: in memory since server start, so only growth since a wait_for armed means anything.
     */
    static final java.util.Map<java.util.UUID, java.util.Map<Bind, Long>> BINDS = new java.util.concurrent.ConcurrentHashMap<>();

    /** Spell Engine ships {@code SpellBindingEvents} since 1.10.7; on an older build the condition would arm and never pass, so it stays unregistered instead. */
    static final boolean HAS_BIND_EVENT = hasBindEvent();

    private static boolean hasBindEvent() {
        try { Class.forName("net.spell_engine.api.spell.event.SpellBindingEvents"); return true; }
        catch (ClassNotFoundException e) { return false; }
    }

    /**
     * {@code amount} spells bound at the Spell Binding Table since the wait_for armed — any spell, one of
     * a listed set, or anything from one {@code pool} (the tag the table offers from). {@code complete}
     * counts only a bind that filled its pool — every tier bound — so "finish your book" is
     * {@code complete: true} with {@code amount} 1. Spells gained any other way (the level-up choice
     * screen, a {@code set_spell} action) never count. Wait_for-only, like {@link CastSpellCondition}.
     */
    public record BindSpellCondition(List<ResourceLocation> spells, String pool, boolean complete, int amount)
            implements Condition, net.ledok.npcsld.dialog.condition.CountingCondition,
                       net.ledok.npcsld.dialog.condition.WaitOnlyCondition {
        public static final MapCodec<BindSpellCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.listOf().optionalFieldOf("spells", List.of()).forGetter(BindSpellCondition::spells),
                Codec.STRING.optionalFieldOf("pool", "").forGetter(BindSpellCondition::pool),
                Codec.BOOL.optionalFieldOf("complete", false).forGetter(BindSpellCondition::complete),
                Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(BindSpellCondition::amount)
        ).apply(i, BindSpellCondition::new));

        @Override public ConditionType<?> type() { return BIND_SPELL; }

        @Override
        public long count(DialogContext ctx) {
            var counts = BINDS.get(ctx.player().getUUID());
            if (counts == null) return 0;
            long sum = 0;
            for (var e : counts.entrySet()) {
                Bind bind = e.getKey();
                if (!spells.isEmpty() && spells.stream().noneMatch(s -> s.toString().equals(bind.spell()))) continue;
                if (!pool.isEmpty() && !pool.equals(bind.pool())) continue;
                if (complete && !bind.complete()) continue;
                sum += e.getValue();
            }
            return sum;
        }

        @Override public boolean test(DialogContext ctx) { return false; }
    }

    // ---------------------------------------------------------------- action

    /** Add or remove each spell on the held item or the spell book (first valid container wins). */
    public record SpellAction(List<ResourceLocation> spells, Where where, boolean add) implements Action {
        public static final MapCodec<SpellAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.listOf().optionalFieldOf("spells", List.of()).forGetter(SpellAction::spells),
                Where.CODEC.optionalFieldOf("where", Where.SPELL_BOOK).forGetter(SpellAction::where),
                Codec.BOOL.optionalFieldOf("add", true).forGetter(SpellAction::add)
        ).apply(i, SpellAction::new));
        @Override public ActionType<?> type() { return SET_SPELL; }
        @Override public void execute(DialogContext ctx) {
            Player player = ctx.player();
            for (ItemStack stack : stacks(player, where == Where.ANY ? Where.SPELL_BOOK : where)) {
                SpellContainer c = SpellContainerHelper.containerFromItemStack(stack);
                if (c == null || !c.isValid()) continue;
                for (ResourceLocation spell : spells) {
                    if (add) SpellContainerHelper.addSpell(player.level(), spell, stack);
                    else SpellContainerHelper.removeSpell(player.level(), spell, stack);
                }
                SpellContainerSource.setDirtyServerSide(player);
                return;
            }
        }
    }

    // ---------------------------------------------------------------- registration

    public static final ConditionType<SpellCondition> HAS_SPELL = new ConditionType<>(SpellCondition.CODEC);
    public static final ConditionType<SpellCountCondition> SPELL_COUNT = new ConditionType<>(SpellCountCondition.CODEC);
    public static final ConditionType<CastSpellCondition> CAST_SPELL = new ConditionType<>(CastSpellCondition.CODEC);
    public static final ConditionType<BindSpellCondition> BIND_SPELL = new ConditionType<>(BindSpellCondition.CODEC);
    public static final ActionType<SpellAction> SET_SPELL = new ActionType<>(SpellAction.CODEC);

    @Override
    public void register() {
        ConditionTypes.REGISTRY.register(id("has_spell"), HAS_SPELL);
        ConditionTypes.REGISTRY.register(id("spell_count"), SPELL_COUNT);
        ConditionTypes.REGISTRY.register(id("cast_spell"), CAST_SPELL);
        ActionTypes.REGISTRY.register(id("set_spell"), SET_SPELL);

        // The event fires on both sides; only the server copy feeds the wait_for counters.
        net.spell_engine.api.spell.event.SpellEvents.SPELL_CAST.register(args -> {
            if (!(args.caster() instanceof net.minecraft.server.level.ServerPlayer player)) return;
            args.spell().unwrapKey().ifPresent(key ->
                    CASTS.computeIfAbsent(player.getUUID(), u -> new java.util.concurrent.ConcurrentHashMap<>())
                            .merge(key.location().toString(), 1L, Long::sum));
        });
        net.ledok.npcsld.api.ServerEvents.SERVER_STOPPED.add(CASTS::clear);

        // Fired by the Spell Binding Table on the server, one call per spell written; the Spell Choice
        // (level-up) screen does NOT fire it, which is exactly the "went and bound it" semantic we want.
        if (HAS_BIND_EVENT) {
            ConditionTypes.REGISTRY.register(id("bind_spell"), BIND_SPELL);
            net.spell_engine.api.spell.event.SpellBindingEvents.SPELL_BOUND.register(args -> {
                if (!(args.player() instanceof net.minecraft.server.level.ServerPlayer player)) return;
                String pool = args.poolId() == null ? "" : args.poolId().toString();
                args.spell().unwrapKey().ifPresent(key ->
                        BINDS.computeIfAbsent(player.getUUID(), u -> new java.util.concurrent.ConcurrentHashMap<>())
                                .merge(new Bind(key.location().toString(), pool, args.isComplete()), 1L, Long::sum));
            });
            net.ledok.npcsld.api.ServerEvents.SERVER_STOPPED.add(BINDS::clear);
        }
    }
}
