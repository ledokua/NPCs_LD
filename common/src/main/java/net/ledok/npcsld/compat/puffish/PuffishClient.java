package net.ledok.npcsld.compat.puffish;

import net.ledok.npcsld.util.Parse;
import net.ledok.npcsld.util.Codecs;
import net.ledok.npcsld.api.NpcsLdClientAddon;
import net.ledok.npcsld.client.editor.Forms;
import net.ledok.npcsld.client.editor.Forms.Field;
import net.ledok.npcsld.client.editor.Forms.Form;
import net.ledok.npcsld.client.editor.SuggestionPicker;
import net.minecraft.resources.ResourceLocation;
import net.puffish.skillsmod.api.SkillsAPI;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static net.ledok.npcsld.compat.puffish.PuffishCompat.*;

/** Editor forms and pickers for {@link PuffishCompat}. */
public final class PuffishClient implements NpcsLdClientAddon {
    private static final ResourceLocation NO_CATEGORY = ResourceLocation.fromNamespaceAndPath("puffish_skills", "category");

    @Override
    public void registerClient() {
        Forms.group(MOD_ID, "Puffish Skills");
        // Lets a wait_for advance when the player actually opens the skills screen (screen_open condition).
        net.ledok.npcsld.client.watch.ClientScreenAliases.register("puffish_skills:screen",
                s -> s instanceof net.puffish.skillsmod.client.gui.SkillsScreen);

        // Category and skill data is server-side; in singleplayer it is in this JVM, on a dedicated server
        // the pickers come up empty and the id can still be typed.
        SuggestionPicker.register("@puffish_categories", () -> {
            List<String> out = new ArrayList<>();
            SkillsAPI.streamCategories().forEach(c -> out.add(c.getId().toString()));
            return out;
        });
        SuggestionPicker.register("@puffish_skills", () -> {
            List<String> out = new ArrayList<>();
            SkillsAPI.streamCategories().forEach(c -> c.streamSkills().forEach(s -> out.add(c.getId() + "#" + s.getId())));
            return out;
        });

        Forms.condition(SKILL, "skill unlocked", () -> new SkillCondition(NO_CATEGORY, "skill", true), Form.of(
                new Field<>("skill (category#skill)", Field.Kind.RESOURCE, List.of("@puffish_skills"),
                        c -> c.category() + "#" + c.skill(),
                        (c, v) -> { var p = splitSkill(v); return new SkillCondition(p.category() != null ? p.category() : c.category(), p.skill(), c.unlocked()); }),
                new Field<>("must be", Field.Kind.ENUM, List.of("unlocked", "locked"),
                        c -> c.unlocked() ? "unlocked" : "locked",
                        (c, v) -> new SkillCondition(c.category(), c.skill(), v.equals("unlocked")))));

        Forms.condition(CATEGORY, "category unlocked", () -> new CategoryCondition(NO_CATEGORY), Form.of(
                new Field<>("category", Field.Kind.RESOURCE, List.of("@puffish_categories"), c -> c.category().toString(),
                        (c, v) -> new CategoryCondition(Parse.id(v).orElse(c.category())))));

        Forms.condition(POINTS, "skill points / level / xp", () -> new PointsCondition(NO_CATEGORY, PointsKind.LEFT, 1, Integer.MAX_VALUE), Form.of(
                new Field<>("category", Field.Kind.RESOURCE, List.of("@puffish_categories"), c -> c.category().toString(),
                        (c, v) -> new PointsCondition(Parse.id(v).orElse(c.category()), c.kind(), c.min(), c.max())),
                new Field<>("which number", Field.Kind.ENUM, List.of("left", "total", "spent", "level", "xp"),
                        c -> Codecs.key(c.kind()),
                        (c, v) -> new PointsCondition(c.category(), PointsKind.valueOf(v.toUpperCase(Locale.ROOT)), c.min(), c.max())),
                new Field<>("min", Field.Kind.INT, List.of(), c -> String.valueOf(c.min()),
                        (c, v) -> new PointsCondition(c.category(), c.kind(), Parse.intOr(v, c.min()), c.max())),
                new Field<>("max (empty = no maximum)", Field.Kind.INT, List.of(), c -> c.max() == Integer.MAX_VALUE ? "" : String.valueOf(c.max()),
                        (c, v) -> new PointsCondition(c.category(), c.kind(), c.min(), v.isBlank() ? Integer.MAX_VALUE : Parse.intOr(v, c.max())))));

        Forms.action(SET_SKILL, "unlock / lock skill", () -> new SkillAction(NO_CATEGORY, "skill", true), Form.of(
                new Field<>("skill (category#skill)", Field.Kind.RESOURCE, List.of("@puffish_skills"),
                        a -> a.category() + "#" + a.skill(),
                        (a, v) -> { var p = splitSkill(v); return new SkillAction(p.category() != null ? p.category() : a.category(), p.skill(), a.unlock()); }),
                new Field<>("do", Field.Kind.ENUM, List.of("unlock", "lock"), a -> a.unlock() ? "unlock" : "lock",
                        (a, v) -> new SkillAction(a.category(), a.skill(), v.equals("unlock")))));

        Forms.action(GIVE, "give / take points or xp", () -> new ProgressAction(NO_CATEGORY, Unit.POINTS, 1), Form.of(
                new Field<>("category", Field.Kind.RESOURCE, List.of("@puffish_categories"), a -> a.category().toString(),
                        (a, v) -> new ProgressAction(Parse.id(v).orElse(a.category()), a.unit(), a.amount())),
                new Field<>("unit", Field.Kind.ENUM, List.of("points", "xp", "percent_of_level"), a -> Codecs.key(a.unit()),
                        (a, v) -> new ProgressAction(a.category(), Unit.valueOf(v.toUpperCase(Locale.ROOT)), a.amount())),
                new Field<>("amount (negative takes; % is of the current level's size)", Field.Kind.FLOAT, List.of(),
                        a -> a.amount() == Math.rint(a.amount()) ? String.valueOf((long) a.amount()) : String.valueOf(a.amount()),
                        (a, v) -> new ProgressAction(a.category(), a.unit(), Parse.doubleOr(v, a.amount())))));

        Forms.action(CATEGORY_OP, "skill category: open / unlock / reset", () -> new CategoryAction(Optional.empty(), CategoryOp.OPEN_SCREEN), Form.of(
                new Field<>("category (empty = the whole skills screen)", Field.Kind.RESOURCE, List.of("@puffish_categories"),
                        a -> a.category().map(ResourceLocation::toString).orElse(""),
                        (a, v) -> new CategoryAction(v.isBlank() ? Optional.empty() : Parse.id(v).or(a::category), a.op())),
                new Field<>("do", Field.Kind.ENUM, List.of("open_screen", "unlock", "lock", "reset_skills"),
                        a -> Codecs.key(a.op()),
                        (a, v) -> new CategoryAction(a.category(), CategoryOp.valueOf(v.toUpperCase(Locale.ROOT))))));
    }

    /** {@code category#skill} as the picker writes it; a bare value is just the skill id. */
    private record SkillRef(ResourceLocation category, String skill) {}

    private static SkillRef splitSkill(String v) {
        int hash = v.indexOf('#');
        if (hash < 0) return new SkillRef(null, v.trim());
        return new SkillRef(ResourceLocation.tryParse(v.substring(0, hash).trim()), v.substring(hash + 1).trim());
    }
}
