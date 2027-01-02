package net.ledok.npcsld.fabric.compat.trinkets;

import dev.emi.trinkets.api.TrinketsApi;
import net.ledok.npcsld.api.NpcsLdClientAddon;
import net.ledok.npcsld.client.editor.Forms;
import net.ledok.npcsld.client.editor.Forms.Field;
import net.ledok.npcsld.client.editor.Forms.Form;
import net.ledok.npcsld.client.editor.SuggestionPicker;
import net.ledok.npcsld.dialog.condition.ItemCondition;
import net.ledok.npcsld.util.Parse;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static net.ledok.npcsld.fabric.compat.trinkets.TrinketsCompat.*;

/** Editor forms and pickers for {@link TrinketsCompat}. */
public final class TrinketsClient implements NpcsLdClientAddon {
    @Override
    public void registerClient() {
        Forms.group(MOD_ID, "Trinkets");

        // Slot ids are data-driven and synced to the client on join; outside a world the picker is empty
        // and the id can still be typed.
        SuggestionPicker.register("@trinket_slots", () -> {
            var level = net.minecraft.client.Minecraft.getInstance().level;
            if (level == null) return List.of();
            List<String> out = new ArrayList<>();
            TrinketsApi.getPlayerSlots(level).forEach((groupName, group) ->
                    group.getSlots().keySet().forEach(slotName -> out.add(groupName + "/" + slotName)));
            Collections.sort(out);
            return out;
        });

        Forms.condition(EQUIPPED, "trinket equipped",
                () -> new EquippedCondition("", Optional.empty(), 1, false, Optional.empty()), Form.of(
                new Field<>("slot (group/slot; bare name = every group; empty = any)", Field.Kind.RESOURCE,
                        List.of("@trinket_slots"), EquippedCondition::slot,
                        (c, v) -> new EquippedCondition(v.trim(), c.item(), c.count(), c.matchData(), c.data())),
                new Field<>("item or #tag (empty = anything)", Field.Kind.ITEM, List.of(), EquippedCondition::itemString,
                        (c, v) -> v.isBlank()
                                ? new EquippedCondition(c.slot(), Optional.empty(), c.count(), c.matchData(), c.data())
                                : ItemCondition.parseItem(v.trim())
                                        .map(e -> new EquippedCondition(c.slot(), Optional.of(e), c.count(), c.matchData(), c.data()))
                                        .orElse(c)),
                new Field<>("count", Field.Kind.INT, List.of(), c -> String.valueOf(c.count()),
                        (c, v) -> new EquippedCondition(c.slot(), c.item(), Math.max(1, Parse.intOr(v, c.count())), c.matchData(), c.data())),
                new Field<>("must match item data (components)", Field.Kind.BOOL, List.of(), c -> String.valueOf(c.matchData()),
                        (c, v) -> new EquippedCondition(c.slot(), c.item(), c.count(), Boolean.parseBoolean(v), c.data())),
                new Field<>("data (picker fills it; JSON patch)", Field.Kind.JSON, List.of(),
                        c -> c.data().map(Forms::patchToJson).orElse(""),
                        (c, v) -> new EquippedCondition(c.slot(), c.item(), c.count(), c.matchData(), Forms.patchOr(v, c.data())))));

        Forms.action(GIVE, "give trinket (into a slot)",
                () -> new GiveTrinketAction(BuiltInRegistries.ITEM.wrapAsHolder(Items.BREAD), "", 1, Optional.empty()), Form.of(
                new Field<>("item", Field.Kind.ITEM, List.of(),
                        a -> BuiltInRegistries.ITEM.getKey(a.item().value()).toString(),
                        (a, v) -> ItemCondition.parseItem(v.trim())
                                .flatMap(e -> e.right())
                                .map(h -> new GiveTrinketAction(h, a.slot(), a.count(), a.data()))
                                .orElse(a)),
                new Field<>("slot (empty = first that accepts it)", Field.Kind.RESOURCE, List.of("@trinket_slots"),
                        GiveTrinketAction::slot,
                        (a, v) -> new GiveTrinketAction(a.item(), v.trim(), a.count(), a.data())),
                new Field<>("count", Field.Kind.INT, List.of(), a -> String.valueOf(a.count()),
                        (a, v) -> new GiveTrinketAction(a.item(), a.slot(), Math.max(1, Math.min(99, Parse.intOr(v, a.count()))), a.data())),
                new Field<>("data (picker fills it; JSON patch)", Field.Kind.JSON, List.of(),
                        a -> a.data().map(Forms::patchToJson).orElse(""),
                        (a, v) -> new GiveTrinketAction(a.item(), a.slot(), a.count(), Forms.patchOr(v, a.data())))));

        Forms.action(MODIFY_SLOTS, "extra trinket slots",
                () -> new ModifySlotsAction("hand/ring", "dialog", 1), Form.of(
                new Field<>("slot (group/slot; bare name = every group)", Field.Kind.RESOURCE,
                        List.of("@trinket_slots"), ModifySlotsAction::slot,
                        (a, v) -> new ModifySlotsAction(v.trim(), a.key(), a.amount())),
                new Field<>("bonus key (same key replaces its old bonus, never stacks)", Field.Kind.TEXT,
                        List.of(), ModifySlotsAction::key,
                        (a, v) -> new ModifySlotsAction(a.slot(), v.trim(), a.amount())),
                new Field<>("amount (negative shrinks; 0 = remove this bonus)", Field.Kind.INT, List.of(),
                        a -> String.valueOf(a.amount()),
                        (a, v) -> new ModifySlotsAction(a.slot(), a.key(),
                                Math.max(-100, Math.min(100, Parse.intOr(v, a.amount())))))));

        Forms.action(CLEAR, "clear trinkets",
                () -> new ClearTrinketsAction("", Optional.empty(), ClearTrinketsAction.Destination.DESTROY), Form.of(
                new Field<>("slot (empty = all slots)", Field.Kind.RESOURCE, List.of("@trinket_slots"),
                        ClearTrinketsAction::slot,
                        (a, v) -> new ClearTrinketsAction(v.trim(), a.item(), a.to())),
                new Field<>("item or #tag (empty = everything)", Field.Kind.ITEM, List.of(), ClearTrinketsAction::itemString,
                        (a, v) -> v.isBlank()
                                ? new ClearTrinketsAction(a.slot(), Optional.empty(), a.to())
                                : ItemCondition.parseItem(v.trim())
                                        .map(e -> new ClearTrinketsAction(a.slot(), Optional.of(e), a.to()))
                                        .orElse(a)),
                new Field<>("removed items go to (destroy = like /clear)", Field.Kind.ENUM,
                        List.of("destroy", "inventory", "drop"),
                        a -> net.ledok.npcsld.util.Codecs.key(a.to()),
                        (a, v) -> new ClearTrinketsAction(a.slot(), a.item(),
                                ClearTrinketsAction.Destination.valueOf(v.toUpperCase(java.util.Locale.ROOT))))));
    }
}
