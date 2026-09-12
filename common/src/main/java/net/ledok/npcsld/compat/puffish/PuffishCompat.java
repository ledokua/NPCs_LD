package net.ledok.npcsld.compat.puffish;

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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.puffish.skillsmod.api.Category;
import net.puffish.skillsmod.api.Skill;
import net.puffish.skillsmod.api.SkillsAPI;

import java.util.Optional;

/**
 * Pufferfish's Skills: conditions on skills, categories and points; actions that unlock, lock, grant
 * points, open the tree and respec. Loaded only when the mod is present — nothing outside this package
 * names a Puffish type.
 */
public final class PuffishCompat implements NpcsLdAddon {
    public static final String MOD_ID = "puffish_skills";
    /** Points handed out by dialogs show up under this source in the skills screen. */
    public static final ResourceLocation POINT_SOURCE = ResourceLocation.fromNamespaceAndPath("npcs_ld", "dialog");

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID, path); }

    static Optional<Category> findCategory(ResourceLocation id) {
        try { return SkillsAPI.getCategory(id); } catch (RuntimeException e) { return Optional.empty(); }
    }

    static Optional<Skill> findSkill(ResourceLocation category, String skill) {
        return findCategory(category).flatMap(c -> c.getSkill(skill));
    }

    static Optional<ServerPlayer> player(DialogContext ctx) {
        return ctx.player() instanceof ServerPlayer p ? Optional.of(p) : Optional.empty();
    }

    // ---------------------------------------------------------------- conditions

    /** {@code category#skill} is how the editor's picker names a skill; split it back apart. */
    public record SkillCondition(ResourceLocation category, String skill, boolean unlocked) implements Condition {
        public static final MapCodec<SkillCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.fieldOf("category").forGetter(SkillCondition::category),
                Codec.STRING.fieldOf("skill").forGetter(SkillCondition::skill),
                Codec.BOOL.optionalFieldOf("unlocked", true).forGetter(SkillCondition::unlocked)
        ).apply(i, SkillCondition::new));
        @Override public ConditionType<?> type() { return SKILL; }
        @Override public boolean test(DialogContext ctx) {
            return player(ctx).flatMap(p -> findSkill(category, skill).map(s -> (s.getState(p) == Skill.State.UNLOCKED) == unlocked)).orElse(false);
        }
    }

    public record CategoryCondition(ResourceLocation category) implements Condition {
        public static final MapCodec<CategoryCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.fieldOf("category").forGetter(CategoryCondition::category)
        ).apply(i, CategoryCondition::new));
        @Override public ConditionType<?> type() { return CATEGORY; }
        @Override public boolean test(DialogContext ctx) {
            return player(ctx).flatMap(p -> findCategory(category).map(c -> c.isUnlocked(p))).orElse(false);
        }
    }

    public enum PointsKind {
        LEFT, TOTAL, SPENT, LEVEL, XP;
        public static final Codec<PointsKind> CODEC = Codecs.lowercaseEnum(PointsKind.class);
    }

    public record PointsCondition(ResourceLocation category, PointsKind kind, int min, int max) implements Condition {
        public static final MapCodec<PointsCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.fieldOf("category").forGetter(PointsCondition::category),
                PointsKind.CODEC.optionalFieldOf("kind", PointsKind.LEFT).forGetter(PointsCondition::kind),
                Codec.INT.optionalFieldOf("min", 0).forGetter(PointsCondition::min),
                Codec.INT.optionalFieldOf("max", Integer.MAX_VALUE).forGetter(PointsCondition::max)
        ).apply(i, PointsCondition::new));
        @Override public ConditionType<?> type() { return POINTS; }
        @Override public boolean test(DialogContext ctx) {
            return player(ctx).flatMap(p -> findCategory(category).map(c -> {
                int v = switch (kind) {
                    case LEFT -> c.getPointsLeft(p);
                    case TOTAL -> c.getPointsTotal(p);
                    case SPENT -> c.getSpentPoints(p);
                    case LEVEL -> c.getExperience().map(e -> e.getLevel(p)).orElse(0);
                    case XP -> c.getExperience().map(e -> e.getTotal(p)).orElse(0);
                };
                return v >= min && v <= max;
            })).orElse(false);
        }
    }

    // ---------------------------------------------------------------- actions

    public record SkillAction(ResourceLocation category, String skill, boolean unlock) implements Action {
        public static final MapCodec<SkillAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.fieldOf("category").forGetter(SkillAction::category),
                Codec.STRING.fieldOf("skill").forGetter(SkillAction::skill),
                Codec.BOOL.optionalFieldOf("unlock", true).forGetter(SkillAction::unlock)
        ).apply(i, SkillAction::new));
        @Override public ActionType<?> type() { return SET_SKILL; }
        @Override public void execute(DialogContext ctx) {
            player(ctx).ifPresent(p -> findSkill(category, skill).ifPresent(s -> { if (unlock) s.unlock(p); else s.lock(p); }));
        }
    }

    public enum Unit {
        POINTS, XP, PERCENT_OF_LEVEL;
        public static final Codec<Unit> CODEC = Codecs.lowercaseEnum(Unit.class);
    }

    /**
     * Give or take progress in a category, in one of three units: skill points (shown under the
     * {@code npcs_ld:dialog} source), a flat amount of XP, or a percentage of what the player's <em>current</em>
     * level costs — so "+50%" is always half a level's worth, whatever the level. Negative takes; XP never
     * drops below 0. A category without experience ignores the XP units.
     */
    public record ProgressAction(ResourceLocation category, Unit unit, double amount) implements Action {
        public static final MapCodec<ProgressAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.fieldOf("category").forGetter(ProgressAction::category),
                Unit.CODEC.optionalFieldOf("unit", Unit.POINTS).forGetter(ProgressAction::unit),
                Codec.DOUBLE.optionalFieldOf("amount", 1d).forGetter(ProgressAction::amount)
        ).apply(i, ProgressAction::new));
        @Override public ActionType<?> type() { return GIVE; }
        @Override public void execute(DialogContext ctx) {
            player(ctx).ifPresent(p -> findCategory(category).ifPresent(c -> {
                if (unit == Unit.POINTS) { c.addPoints(p, POINT_SOURCE, (int) Math.round(amount)); return; }
                c.getExperience().ifPresent(xp -> {
                    double delta = unit == Unit.XP ? amount : xp.getRequired(xp.getLevel(p)) * amount / 100.0;
                    xp.setTotal(p, Math.max(0, xp.getTotal(p) + (int) Math.round(delta)));
                });
            }));
        }
    }

    public enum CategoryOp {
        UNLOCK, LOCK, RESET_SKILLS, OPEN_SCREEN;
        public static final Codec<CategoryOp> CODEC = Codecs.lowercaseEnum(CategoryOp.class);
    }

    /** Category-level operations; an empty category with OPEN_SCREEN opens the whole skills screen. */
    public record CategoryAction(Optional<ResourceLocation> category, CategoryOp op) implements Action {
        public static final MapCodec<CategoryAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.optionalFieldOf("category").forGetter(CategoryAction::category),
                CategoryOp.CODEC.optionalFieldOf("op", CategoryOp.OPEN_SCREEN).forGetter(CategoryAction::op)
        ).apply(i, CategoryAction::new));
        @Override public ActionType<?> type() { return CATEGORY_OP; }
        @Override public void execute(DialogContext ctx) {
            player(ctx).ifPresent(p -> {
                if (category.isEmpty()) { if (op == CategoryOp.OPEN_SCREEN) SkillsAPI.openScreen(p); return; }
                findCategory(category.get()).ifPresent(c -> {
                    switch (op) {
                        case UNLOCK -> c.unlock(p);
                        case LOCK -> c.lock(p);
                        case RESET_SKILLS -> c.resetSkills(p);
                        case OPEN_SCREEN -> c.openScreen(p);
                    }
                });
            });
        }
    }

    // ---------------------------------------------------------------- registration

    public static final ConditionType<SkillCondition> SKILL = new ConditionType<>(SkillCondition.CODEC);
    public static final ConditionType<CategoryCondition> CATEGORY = new ConditionType<>(CategoryCondition.CODEC);
    public static final ConditionType<PointsCondition> POINTS = new ConditionType<>(PointsCondition.CODEC);
    public static final ActionType<SkillAction> SET_SKILL = new ActionType<>(SkillAction.CODEC);
    public static final ActionType<ProgressAction> GIVE = new ActionType<>(ProgressAction.CODEC);
    public static final ActionType<CategoryAction> CATEGORY_OP = new ActionType<>(CategoryAction.CODEC);

    @Override
    public void register() {
        ConditionTypes.REGISTRY.register(id("skill"), SKILL);
        ConditionTypes.REGISTRY.register(id("category"), CATEGORY);
        ConditionTypes.REGISTRY.register(id("points"), POINTS);
        ActionTypes.REGISTRY.register(id("set_skill"), SET_SKILL);
        ActionTypes.REGISTRY.register(id("give"), GIVE);
        ActionTypes.REGISTRY.register(id("category"), CATEGORY_OP);
    }
}
