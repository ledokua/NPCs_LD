package net.ledok.npcsld.compat.spellengine;

import net.ledok.npcsld.util.Parse;
import net.ledok.npcsld.util.Codecs;
import net.ledok.npcsld.api.NpcsLdClientAddon;
import net.ledok.npcsld.client.editor.Forms;
import net.ledok.npcsld.client.editor.Forms.Field;
import net.ledok.npcsld.client.editor.Forms.Form;
import net.ledok.npcsld.client.editor.SuggestionPicker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;
import net.spell_engine.api.spell.registry.SpellRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static net.ledok.npcsld.compat.spellengine.SpellEngineCompat.*;

/** Editor forms and the spell picker for {@link SpellEngineCompat}. Spells are picked several at a time. */
public final class SpellEngineClient implements NpcsLdClientAddon {
    private static final List<String> WHERE = List.of("any", "held", "spell_book");
    private static final List<String> SPELLS = List.of("@spells");

    @Override
    public void registerClient() {
        Forms.group(MOD_ID, "Spell Engine");
        SuggestionPicker.register("@spells", () -> {
            List<String> out = new ArrayList<>();
            var level = Minecraft.getInstance().level;
            if (level != null) level.registryAccess().registry(SpellRegistry.KEY)
                    .ifPresent(r -> r.keySet().forEach(k -> out.add(k.toString())));
            return out;
        }, SpellEngineClient::spellName);

        Forms.condition(HAS_SPELL, "has spells", () -> new SpellCondition(List.of(), Where.ANY, Match.ANY, 1), Form.of(
                new Field<>("spells", Field.Kind.LIST, SPELLS, c -> join(c.spells()),
                        (c, v) -> new SpellCondition(ids(v), c.where(), c.match(), c.required())),
                new Field<>("look in", Field.Kind.ENUM, WHERE, c -> Codecs.key(c.where()),
                        (c, v) -> new SpellCondition(c.spells(), Where.valueOf(v.toUpperCase(Locale.ROOT)), c.match(), c.required())),
                new Field<>("must have", Field.Kind.ENUM, List.of("any", "all", "at_least"), c -> Codecs.key(c.match()),
                        (c, v) -> new SpellCondition(c.spells(), c.where(), Match.valueOf(v.toUpperCase(Locale.ROOT)), c.required())),
                new Field<>("at least this many (for 'at_least')", Field.Kind.INT, List.of(), c -> String.valueOf(c.required()),
                        (c, v) -> new SpellCondition(c.spells(), c.where(), c.match(), Parse.intOr(v, c.required())))));

        Forms.condition(SPELL_COUNT, "spells known (count)", () -> new SpellCountCondition(Where.ANY, 1), Form.of(
                new Field<>("look in", Field.Kind.ENUM, WHERE, c -> Codecs.key(c.where()),
                        (c, v) -> new SpellCountCondition(Where.valueOf(v.toUpperCase(Locale.ROOT)), c.amount())),
                new Field<>("amount (in a Wait For: NEW spells since it starts)", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.amount()),
                        (c, v) -> new SpellCountCondition(c.where(), Math.max(1, Parse.intOr(v, c.amount()))))));

        Forms.action(SET_SPELL, "add / remove spells", () -> new SpellAction(List.of(), Where.SPELL_BOOK, true), Form.of(
                new Field<>("spells", Field.Kind.LIST, SPELLS, a -> join(a.spells()),
                        (a, v) -> new SpellAction(ids(v), a.where(), a.add())),
                new Field<>("on", Field.Kind.ENUM, List.of("spell_book", "held"), a -> Codecs.key(a.where()),
                        (a, v) -> new SpellAction(a.spells(), Where.valueOf(v.toUpperCase(Locale.ROOT)), a.add())),
                new Field<>("do", Field.Kind.ENUM, List.of("add", "remove"), a -> a.add() ? "add" : "remove",
                        (a, v) -> new SpellAction(a.spells(), a.where(), v.equals("add")))));

        Forms.condition(CAST_SPELL, "spells cast (wait for only)", () -> new CastSpellCondition(List.of(), 1), Form.of(
                new Field<>("spells (empty = any spell)", Field.Kind.LIST, SPELLS, c -> join(c.spells()),
                        (c, v) -> new CastSpellCondition(ids(v), c.amount())),
                new Field<>("times (counted from when the wait starts)", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.amount()),
                        (c, v) -> new CastSpellCondition(c.spells(), Math.max(1, Parse.intOr(v, c.amount()))))));

        // Only when the running Spell Engine fires the bind event (1.10.7+) — the common side skips the
        // type otherwise, and a palette entry for an unregistered type would just fail to save.
        if (HAS_BIND_EVENT) {
            SuggestionPicker.register("@spell_pools", () -> {
                List<String> out = new ArrayList<>();
                var level = Minecraft.getInstance().level;
                if (level != null) level.registryAccess().registry(SpellRegistry.KEY)
                        .ifPresent(r -> r.getTagNames().forEach(t -> out.add(t.location().toString())));
                return out;
            });

            Forms.condition(BIND_SPELL, "spells bound (wait for only)",
                    () -> new BindSpellCondition(List.of(), "", false, 1), Form.of(
                    new Field<>("spells (empty = any spell)", Field.Kind.LIST, SPELLS, c -> join(c.spells()),
                            (c, v) -> new BindSpellCondition(ids(v), c.pool(), c.complete(), c.amount())),
                    new Field<>("pool (empty = any pool)", Field.Kind.RESOURCE, List.of("@spell_pools"),
                            BindSpellCondition::pool,
                            (c, v) -> new BindSpellCondition(c.spells(), v.trim(), c.complete(), c.amount())),
                    new Field<>("only a bind that fills its pool", Field.Kind.BOOL, List.of(),
                            c -> String.valueOf(c.complete()),
                            (c, v) -> new BindSpellCondition(c.spells(), c.pool(), Boolean.parseBoolean(v), c.amount())),
                    new Field<>("amount (binds since the Wait For starts)", Field.Kind.INT, List.of(),
                            c -> String.valueOf(c.amount()),
                            (c, v) -> new BindSpellCondition(c.spells(), c.pool(), c.complete(), Math.max(1, Parse.intOr(v, c.amount()))))));
        }
    }

    /** Spell Engine's lang convention: {@code spell.<namespace>.<path>.name}. Untranslated → the id shows instead. */
    private static String spellName(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return id;
        String key = "spell." + rl.getNamespace() + "." + rl.getPath() + ".name";
        return I18n.exists(key) ? I18n.get(key) : id;
    }

    private static String join(List<ResourceLocation> ids) {
        return SuggestionPicker.joinList(ids.stream().map(ResourceLocation::toString).toList());
    }

    private static List<ResourceLocation> ids(String csv) {
        List<ResourceLocation> out = new ArrayList<>();
        for (String s : SuggestionPicker.splitList(csv)) { ResourceLocation rl = ResourceLocation.tryParse(s); if (rl != null) out.add(rl); }
        return out;
    }
}
