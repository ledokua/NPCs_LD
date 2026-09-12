package net.ledok.npcsld.fabric.compat.trinkets;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.emi.trinkets.api.SlotReference;
import dev.emi.trinkets.api.TrinketInventory;
import dev.emi.trinkets.api.TrinketsApi;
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
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Trinkets: a condition on what the player wears in trinket slots, actions that equip into or clear them.
 * Slots are addressed by a forgiving string: {@code "hand/ring"} is one slot type, a bare {@code "ring"}
 * means that slot name in every group (rings live in both {@code hand} and {@code offhand}), a bare group
 * like {@code "hand"} means the whole group, and empty means everything. The condition reads live state and
 * polls cleanly, so the same type works in a Condition node and behind a wait_for ("put on the ring I gave
 * you"). Equip/unequip side effects (attributes, {@code Trinket#onEquip}) need no help here — Trinkets
 * diffs the inventories every entity tick and fires them itself.
 */
public final class TrinketsCompat implements NpcsLdAddon {
    public static final String MOD_ID = "trinkets";

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID, path); }

    /** Every trinket inventory of the player the slot spec names (see class doc for the forms). */
    static List<TrinketInventory> inventories(LivingEntity entity, String slot) {
        List<TrinketInventory> out = new ArrayList<>();
        String want = slot.trim();
        TrinketsApi.getTrinketComponent(entity).ifPresent(comp ->
                comp.getInventory().forEach((group, slots) -> slots.forEach((name, inv) -> {
                    if (slotMatches(group, name, want)) out.add(inv);
                })));
        return out;
    }

    static boolean slotMatches(String group, String name, String want) {
        if (want.isEmpty()) return true;
        int sep = want.indexOf('/');
        if (sep >= 0) return group.equals(want.substring(0, sep)) && name.equals(want.substring(sep + 1));
        return name.equals(want) || group.equals(want);
    }

    /** What Trinkets itself checks before an insert: the slot's validator predicates, then the trinket's veto. */
    static boolean canInsert(ItemStack stack, SlotReference ref, LivingEntity entity) {
        return TrinketsApi.evaluatePredicateSet(ref.inventory().getSlotType().getValidatorPredicates(), stack, ref, entity)
                && TrinketsApi.getTrinket(stack.getItem()).canEquip(stack, ref, entity);
    }

    // ---------------------------------------------------------------- conditions

    /**
     * The player wears at least {@code count} matching items in the named slots — any occupied slot at all
     * with both {@code slot} and {@code item} left empty. Data-component matching works exactly like the
     * vanilla "item in inventory" condition: a quest ring carrying a {@code custom_data} tag only counts
     * with {@code matchData} set and the same {@code data}.
     */
    public record EquippedCondition(String slot, Optional<Either<TagKey<Item>, Holder<Item>>> item, int count,
                                    boolean matchData, Optional<DataComponentPatch> data) implements Condition {
        public static final MapCodec<EquippedCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.optionalFieldOf("slot", "").forGetter(EquippedCondition::slot),
                ItemCondition.ITEM_OR_TAG.optionalFieldOf("item").forGetter(EquippedCondition::item),
                Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("count", 1).forGetter(EquippedCondition::count),
                Codec.BOOL.optionalFieldOf("match_data", false).forGetter(EquippedCondition::matchData),
                DataComponentPatch.CODEC.optionalFieldOf("data").forGetter(EquippedCondition::data)
        ).apply(i, EquippedCondition::new));

        /** The item/tag as the string form the codec uses, or "" for any item. */
        public String itemString() {
            return item.map(e -> e.map(t -> "#" + t.location(),
                    h -> BuiltInRegistries.ITEM.getKey(h.value()).toString())).orElse("");
        }

        @Override public ConditionType<?> type() { return EQUIPPED; }

        @Override public boolean test(DialogContext ctx) {
            DataComponentPatch want = matchData ? data.orElse(DataComponentPatch.EMPTY) : null;
            int total = 0;
            for (TrinketInventory inv : inventories(ctx.player(), slot)) {
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    ItemStack stack = inv.getItem(i);
                    if (stack.isEmpty()) continue;
                    if (item.isPresent() && !item.get().map(stack::is, h -> stack.is(h.value()))) continue;
                    if (want != null && !stack.getComponentsPatch().equals(want)) continue;
                    total += stack.getCount();
                    if (total >= count) return true;
                }
            }
            return false;
        }
    }

    // ---------------------------------------------------------------- actions

    /**
     * Equips an item into the first free slot the spec names that will accept it (validator tags plus the
     * trinket's own veto). When no named slot is free or willing — or the player simply has none — it falls
     * back to the vanilla give: into the inventory, or dropped at their feet. {@code data} components are
     * applied before the slot check, so a validator that reads them sees the final stack.
     */
    public record GiveTrinketAction(Holder<Item> item, String slot, int count,
                                    Optional<DataComponentPatch> data) implements Action {
        public static final MapCodec<GiveTrinketAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                BuiltInRegistries.ITEM.holderByNameCodec().fieldOf("item").forGetter(GiveTrinketAction::item),
                Codec.STRING.optionalFieldOf("slot", "").forGetter(GiveTrinketAction::slot),
                Codec.intRange(1, 99).optionalFieldOf("count", 1).forGetter(GiveTrinketAction::count),
                DataComponentPatch.CODEC.optionalFieldOf("data").forGetter(GiveTrinketAction::data)
        ).apply(i, GiveTrinketAction::new));

        @Override public ActionType<?> type() { return GIVE; }

        @Override public void execute(DialogContext ctx) {
            var player = ctx.player();
            ItemStack stack = new ItemStack(item, Math.min(count, item.value().getDefaultMaxStackSize()));
            data.ifPresent(stack::applyComponents);
            for (TrinketInventory inv : inventories(player, slot)) {
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    if (!inv.getItem(i).isEmpty()) continue;
                    if (!canInsert(stack, new SlotReference(inv, i), player)) continue;
                    inv.setItem(i, stack);
                    return;
                }
            }
            if (!player.getInventory().add(stack)) player.drop(stack, false);
        }
    }

    /**
     * Empties trinket slots. {@code slot} narrows it to slots, {@code item} to one item or {@code #tag} —
     * both empty strips everything the player wears. {@code to} says where the removed items go:
     * {@code destroy} is a vanilla {@code /clear} (an NPC confiscating), {@code inventory} unequips into
     * the player's bags — "take it off, but you keep it" — and {@code drop} throws them at their feet.
     */
    public record ClearTrinketsAction(String slot, Optional<Either<TagKey<Item>, Holder<Item>>> item,
                                      Destination to) implements Action {
        public enum Destination {
            DESTROY, INVENTORY, DROP;
            public static final Codec<Destination> CODEC = net.ledok.npcsld.util.Codecs.lowercaseEnum(Destination.class);
        }

        public static final MapCodec<ClearTrinketsAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.optionalFieldOf("slot", "").forGetter(ClearTrinketsAction::slot),
                ItemCondition.ITEM_OR_TAG.optionalFieldOf("item").forGetter(ClearTrinketsAction::item),
                Destination.CODEC.optionalFieldOf("to", Destination.DESTROY).forGetter(ClearTrinketsAction::to)
        ).apply(i, ClearTrinketsAction::new));

        /** The item/tag as the string form the codec uses, or "" for any item. */
        public String itemString() {
            return item.map(e -> e.map(t -> "#" + t.location(),
                    h -> BuiltInRegistries.ITEM.getKey(h.value()).toString())).orElse("");
        }

        @Override public ActionType<?> type() { return CLEAR; }

        @Override public void execute(DialogContext ctx) {
            var player = ctx.player();
            for (TrinketInventory inv : inventories(player, slot)) {
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    ItemStack stack = inv.getItem(i);
                    if (stack.isEmpty()) continue;
                    if (item.isPresent() && !item.get().map(stack::is, h -> stack.is(h.value()))) continue;
                    inv.setItem(i, ItemStack.EMPTY);
                    switch (to) {
                        case DESTROY -> { }
                        case INVENTORY -> { if (!player.getInventory().add(stack)) player.drop(stack, false); }
                        case DROP -> player.drop(stack, false);
                    }
                }
            }
        }
    }

    /**
     * Grants this player extra copies of a trinket slot (or takes them back) — Trinkets sizes each slot
     * per entity from attribute-style modifiers, so "a second ring slot" is a per-player, persistent fact
     * saved with them. The bonus is keyed: re-running the action with the same {@code key} replaces the
     * old bonus instead of stacking (dialogs are re-enterable), and {@code amount} 0 removes it. Shrinking
     * below what is worn drops the overflow at the player's feet — Trinkets' rule, not ours.
     */
    public record ModifySlotsAction(String slot, String key, int amount) implements Action {
        public static final MapCodec<ModifySlotsAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("slot").forGetter(ModifySlotsAction::slot),
                Codec.STRING.optionalFieldOf("key", "dialog").forGetter(ModifySlotsAction::key),
                Codec.intRange(-100, 100).optionalFieldOf("amount", 1).forGetter(ModifySlotsAction::amount)
        ).apply(i, ModifySlotsAction::new));

        @Override public ActionType<?> type() { return MODIFY_SLOTS; }

        @Override public void execute(DialogContext ctx) {
            ResourceLocation modifierId = net.ledok.npcsld.NpcsLd.id("slot_bonus/"
                    + key.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_"));
            for (TrinketInventory inv : inventories(ctx.player(), slot)) {
                // Remove-then-add: TrinketInventory#addModifier replaces by id in its map but would leave
                // a stale entry with the old amount in the by-operation and persistent sets.
                inv.removeModifier(modifierId);
                if (amount != 0) {
                    inv.addPersistentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                            modifierId, amount, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
                }
            }
        }
    }

    // ---------------------------------------------------------------- registration

    public static final ConditionType<EquippedCondition> EQUIPPED = new ConditionType<>(EquippedCondition.CODEC);
    public static final ActionType<GiveTrinketAction> GIVE = new ActionType<>(GiveTrinketAction.CODEC);
    public static final ActionType<ClearTrinketsAction> CLEAR = new ActionType<>(ClearTrinketsAction.CODEC);
    public static final ActionType<ModifySlotsAction> MODIFY_SLOTS = new ActionType<>(ModifySlotsAction.CODEC);

    @Override
    public void register() {
        ConditionTypes.REGISTRY.register(id("equipped"), EQUIPPED);
        ActionTypes.REGISTRY.register(id("give"), GIVE);
        ActionTypes.REGISTRY.register(id("clear"), CLEAR);
        ActionTypes.REGISTRY.register(id("modify_slots"), MODIFY_SLOTS);
    }
}
