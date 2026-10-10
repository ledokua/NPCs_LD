package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.util.Parse;
import net.ledok.npcsld.NpcsLd;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.action.ActionType;
import net.ledok.npcsld.dialog.action.ActionTypes;
import net.ledok.npcsld.dialog.action.CloseDialogAction;
import net.ledok.npcsld.dialog.action.GiveItemAction;
import net.ledok.npcsld.dialog.action.OpenDialogAction;
import net.ledok.npcsld.dialog.action.RunCommandAction;
import net.ledok.npcsld.dialog.action.PlaySoundAction;
import net.ledok.npcsld.dialog.action.SetPoseAction;
import net.ledok.npcsld.dialog.action.TeleportAction;
import net.ledok.npcsld.dialog.action.XpAction;
import net.ledok.npcsld.dialog.action.ClearItemAction;
import net.ledok.npcsld.dialog.action.MessageAction;
import net.ledok.npcsld.dialog.action.AdvancementAction;
import net.ledok.npcsld.dialog.action.FlagOpAction;
import net.ledok.npcsld.dialog.action.HealAction;
import net.ledok.npcsld.dialog.condition.TimeCondition;
import net.ledok.npcsld.dialog.condition.WeatherCondition;
import net.ledok.npcsld.dialog.condition.BiomeCondition;
import net.ledok.npcsld.dialog.condition.DimensionCondition;
import net.ledok.npcsld.dialog.condition.XpLevelCondition;
import net.ledok.npcsld.dialog.condition.ScoreboardCondition;
import net.ledok.npcsld.dialog.condition.EquipmentCondition;
import net.ledok.npcsld.dialog.condition.AttributeCondition;
import net.ledok.npcsld.dialog.condition.TalkingCondition;
import net.ledok.npcsld.dialog.condition.AdvancementCondition;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.ConditionType;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.ledok.npcsld.dialog.condition.FlagCondition;
import net.ledok.npcsld.dialog.condition.BlockBrokenCondition;
import net.ledok.npcsld.dialog.condition.DamageDealtCondition;
import net.ledok.npcsld.dialog.condition.EntityKilledCondition;
import net.ledok.npcsld.dialog.condition.ItemCondition;
import net.ledok.npcsld.dialog.condition.ItemUsedCondition;
import net.ledok.npcsld.dialog.condition.KeyCondition;
import net.ledok.npcsld.dialog.condition.MenuOpenCondition;
import net.ledok.npcsld.dialog.condition.NpcDistanceCondition;
import net.ledok.npcsld.dialog.condition.PermissionCondition;
import net.ledok.npcsld.dialog.condition.PlayerHealthCondition;
import net.ledok.npcsld.dialog.condition.ScreenOpenCondition;
import net.ledok.npcsld.dialog.condition.TalkedAgainCondition;
import net.ledok.npcsld.dialog.condition.UsingItemCondition;
import net.ledok.npcsld.dialog.action.CloseScreenAction;
import net.ledok.npcsld.dialog.DialogManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Declarative field lists for editing values in the inspector. Built-in condition/action types register a
 * {@link Form}; anything without one falls back to a raw JSON editor through its codec, so third-party types
 * remain editable.
 */
public final class Forms {
    private Forms() {}

    /** One editable property: read as a string, written back producing a new value. */
    public record Field<T>(String label, Kind kind, List<String> options, Function<T, String> get, BiFunction<T, String, T> set) {
        /** {@code LIST}: several ids from a {@code @marker} source, kept as a comma-separated string. */
        /**
         * {@code COMPONENT} values are the text component as JSON ({@link #toJson} with
         * {@code ComponentSerialization.CODEC}); the editor shows them as Markdown, or as JSON when Markdown can't
         * express the component.
         */
        public enum Kind { TEXT, INT, FLOAT, BOOL, ENUM, ITEM, RESOURCE, JSON, COMPONENT, LIST }
    }

    public record Form<T>(List<Field<T>> fields) {
        @SafeVarargs
        public static <T> Form<T> of(Field<T>... fields) { return new Form<>(List.of(fields)); }
    }

    /** A type's display name, default instance and (optional) form. */
    public record Entry<T>(String label, Supplier<T> defaults, Optional<Form<T>> form) {}

    public static final Map<ConditionType<?>, Entry<? extends Condition>> CONDITIONS = new HashMap<>();
    public static final Map<ActionType<?>, Entry<? extends Action>> ACTIONS = new HashMap<>();

    // ---------------------------------------------------------------- groups

    /**
     * Types are grouped in the pickers by the namespace of their id: everything NPCs_LD ships is "Vanilla",
     * a compat module registers its group name, and an addon that registers nothing is grouped under its
     * namespace as-is — so third-party types are never lost, just unlabelled.
     */
    private static final Map<String, String> GROUPS = new java.util.LinkedHashMap<>();
    public static final String VANILLA = "Vanilla";

    static {
        group(NpcsLd.MOD_ID, VANILLA);
    }

    public static void group(String namespace, String label) { GROUPS.put(namespace, label); }

    public static String groupOf(ResourceLocation id) {
        return GROUPS.getOrDefault(id.getNamespace(), id.getNamespace());
    }

    public static String conditionGroup(ConditionType<?> t) { return groupOf(ConditionTypes.REGISTRY.idOf(t)); }
    public static String actionGroup(ActionType<?> t) { return groupOf(ActionTypes.REGISTRY.idOf(t)); }

    /** Group labels in registration order, Vanilla first, only those with at least one type. */
    public static List<String> conditionGroups() {
        return groupsOf(conditionTypes().stream().map(Forms::conditionGroup).toList());
    }

    public static List<String> actionGroups() {
        return groupsOf(actionTypes().stream().map(Forms::actionGroup).toList());
    }

    private static List<String> groupsOf(List<String> present) {
        List<String> out = new ArrayList<>();
        for (String label : GROUPS.values()) if (present.contains(label) && !out.contains(label)) out.add(label);
        for (String label : present) if (!out.contains(label)) out.add(label); // unlabelled addon namespaces
        return out;
    }

    public static List<ConditionType<?>> conditionTypes(String group) {
        return conditionTypes().stream().filter(t -> conditionGroup(t).equals(group)).toList();
    }

    public static List<ActionType<?>> actionTypes(String group) {
        return actionTypes().stream().filter(t -> actionGroup(t).equals(group)).toList();
    }

    public static <C extends Condition> void condition(ConditionType<C> type, String label, Supplier<C> defaults, Form<C> form) {
        CONDITIONS.put(type, new Entry<>(label, defaults, Optional.ofNullable(form)));
    }

    public static <A extends Action> void action(ActionType<A> type, String label, Supplier<A> defaults, Form<A> form) {
        ACTIONS.put(type, new Entry<>(label, defaults, Optional.ofNullable(form)));
    }

    public static String conditionLabel(ConditionType<?> t) {
        Entry<?> e = CONDITIONS.get(t);
        return e != null ? e.label() : ConditionTypes.REGISTRY.idOf(t).toString();
    }

    public static String actionLabel(ActionType<?> t) {
        Entry<?> e = ACTIONS.get(t);
        return e != null ? e.label() : ActionTypes.REGISTRY.idOf(t).toString();
    }

    public static Condition defaultCondition(ConditionType<?> t) {
        Entry<?> e = CONDITIONS.get(t);
        if (e != null) return (Condition) e.defaults().get();
        return FlagCondition.isSet("flag");
    }

    public static Action defaultAction(ActionType<?> t) {
        Entry<?> e = ACTIONS.get(t);
        if (e != null) return (Action) e.defaults().get();
        return new CloseDialogAction();
    }

    // ---------------------------------------------------------------- raw JSON fallback

    public static <T> String toJson(Codec<T> codec, T value) {
        return codec.encodeStart(DialogManager.ops(), value).result().map(DialogManager.GSON::toJson).orElse("{}");
    }

    public static <T> Optional<T> fromJson(Codec<T> codec, String json) {
        try {
            JsonElement el = JsonParser.parseString(json);
            return codec.parse(DialogManager.ops(), el).result();
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    // ---------------------------------------------------------------- built-ins

    private static String itemId(Item item) { return BuiltInRegistries.ITEM.getKey(item).toString(); }

    private static Optional<net.minecraft.core.Holder<Item>> item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return Optional.empty();
        return BuiltInRegistries.ITEM.getOptional(rl).map(BuiltInRegistries.ITEM::wrapAsHolder);
    }
    private static float parseFloat(String s, float dflt) { try { return Float.parseFloat(s.trim()); } catch (NumberFormatException e) { return dflt; } }

    static {
        condition(ConditionTypes.PLAYER_HEALTH, "player health %", () -> new PlayerHealthCondition(0, 50), Form.of(
                new Field<>("min %", Field.Kind.FLOAT, List.of(), c -> String.valueOf(c.minPercent()), (c, v) -> new PlayerHealthCondition(parseFloat(v, c.minPercent()), c.maxPercent())),
                new Field<>("max %", Field.Kind.FLOAT, List.of(), c -> String.valueOf(c.maxPercent()), (c, v) -> new PlayerHealthCondition(c.minPercent(), parseFloat(v, c.maxPercent())))));
        condition(ConditionTypes.ADVANCEMENT, "advancement", () -> new AdvancementCondition(ResourceLocation.withDefaultNamespace("story/mine_stone")), Form.of(
                new Field<>("advancement", Field.Kind.RESOURCE, List.of("@advancements"), c -> c.advancement().toString(),
                        (c, v) -> Optional.ofNullable(ResourceLocation.tryParse(v)).map(AdvancementCondition::new).orElse(c))));
        condition(ConditionTypes.FLAG, "flag", () -> FlagCondition.isSet("flag"), Form.of(
                new Field<>("key", Field.Kind.TEXT, List.of(), FlagCondition::key, (c, v) -> new FlagCondition(v, c.value(), c.op())),
                new Field<>("compare", Field.Kind.ENUM, List.of("is_set", "equals", "not_equals", "greater", "greater_eq", "less", "less_eq"),
                        c -> c.effectiveOp().name().toLowerCase(java.util.Locale.ROOT),
                        (c, v) -> new FlagCondition(c.key(), c.value(), Optional.of(FlagCondition.Op.valueOf(v.toUpperCase(java.util.Locale.ROOT))))),
                new Field<>("value (ignored for is_set)", Field.Kind.TEXT, List.of(), c -> c.value().orElse(""),
                        (c, v) -> new FlagCondition(c.key(), v.isBlank() ? Optional.empty() : Optional.of(v), c.op()))));
        condition(ConditionTypes.ITEM, "item in inventory", () -> new ItemCondition(BuiltInRegistries.ITEM.wrapAsHolder(Items.EMERALD), 1), Form.of(
                new Field<>("item (or #tag)", Field.Kind.ITEM, List.of(), ItemCondition::itemString,
                        (c, v) -> ItemCondition.parseItem(v.trim())
                                .map(e -> new ItemCondition(e, c.count(), c.matchData(), c.data())).orElse(c)),
                new Field<>("count", Field.Kind.INT, List.of(), c -> String.valueOf(c.count()),
                        (c, v) -> new ItemCondition(c.item(), Math.max(1, Parse.intOr(v, c.count())), c.matchData(), c.data())),
                new Field<>("must match item data (components)", Field.Kind.BOOL, List.of(), c -> String.valueOf(c.matchData()),
                        (c, v) -> new ItemCondition(c.item(), c.count(), Boolean.parseBoolean(v), c.data())),
                new Field<>("data (picker fills it; JSON patch)", Field.Kind.JSON, List.of(),
                        c -> c.data().map(Forms::patchToJson).orElse(""),
                        (c, v) -> new ItemCondition(c.item(), c.count(), c.matchData(), patchFromJson(v)))));
        condition(ConditionTypes.PERMISSION, "permission level", () -> new PermissionCondition(2), Form.of(
                new Field<>("level (0-4)", Field.Kind.INT, List.of(), c -> String.valueOf(c.level()), (c, v) -> new PermissionCondition(Math.max(0, Math.min(4, Parse.intOr(v, c.level())))))));

        List<String> runAs = List.of("npc", "player", "server");
        action(ActionTypes.RUN_COMMAND, "run command", () -> new RunCommandAction("say hi", DialogContext.RunAs.NPC, 2), Form.of(
                new Field<>("command", Field.Kind.TEXT, List.of(), RunCommandAction::command, (a, v) -> new RunCommandAction(v, a.runAs(), a.permissionLevel())),
                new Field<>("run as", Field.Kind.ENUM, runAs, a -> a.runAs().name().toLowerCase(java.util.Locale.ROOT),
                        (a, v) -> new RunCommandAction(a.command(), DialogContext.RunAs.valueOf(v.toUpperCase(java.util.Locale.ROOT)), a.permissionLevel())),
                new Field<>("permission level", Field.Kind.INT, List.of(), a -> String.valueOf(a.permissionLevel()),
                        (a, v) -> new RunCommandAction(a.command(), a.runAs(), Math.max(0, Math.min(4, Parse.intOr(v, a.permissionLevel())))))));
        List<Field<GiveItemAction>> giveFields = new ArrayList<>(List.of(
                new Field<>("item", Field.Kind.ITEM, List.of(), a -> itemId(a.item().value()),
                        (a, v) -> item(v).map(h -> new GiveItemAction(h, a.count(), a.data(), a.powerLevel())).orElse(a)),
                new Field<>("count", Field.Kind.INT, List.of(), a -> String.valueOf(a.count()),
                        (a, v) -> new GiveItemAction(a.item(), Math.max(1, Parse.intOr(v, a.count())), a.data(), a.powerLevel())),
                new Field<>("data (picker fills it; JSON patch)", Field.Kind.JSON, List.of(),
                        a -> a.data().map(Forms::patchToJson).orElse(""),
                        (a, v) -> new GiveItemAction(a.item(), a.count(), patchFromJson(v), a.powerLevel()))));
        // Item-scaling compat (Dungeon Difficulty) installs the scaler during main init, before forms build.
        if (GiveItemAction.POWER_SCALER != null) {
            giveFields.add(new Field<>("power level (Dungeon Difficulty, 0 = off)", Field.Kind.INT, List.of(),
                    a -> String.valueOf(a.powerLevel()),
                    (a, v) -> new GiveItemAction(a.item(), a.count(), a.data(), Math.max(0, Parse.intOr(v, a.powerLevel())))));
        }
        action(ActionTypes.GIVE_ITEM, "give item", () -> new GiveItemAction(BuiltInRegistries.ITEM.wrapAsHolder(Items.BREAD), 1),
                new Form<>(List.copyOf(giveFields)));
        action(ActionTypes.CLOSE_DIALOG, "close dialog", CloseDialogAction::new, Form.of());
        action(ActionTypes.PLAY_SOUND, "play sound", () -> new PlaySoundAction(
                        ResourceLocation.withDefaultNamespace("entity.villager.yes"), 1f, 1f, PlaySoundAction.At.NPC, PlaySoundAction.Hearers.EVERYONE), Form.of(
                new Field<>("sound id", Field.Kind.RESOURCE, List.of("@sounds"),
                        a -> a.sound().toString(),
                        (a, v) -> Optional.ofNullable(ResourceLocation.tryParse(v))
                                .map(rl -> new PlaySoundAction(rl, a.volume(), a.pitch(), a.at(), a.hearers())).orElse(a)),
                new Field<>("volume", Field.Kind.FLOAT, List.of(), a -> String.valueOf(a.volume()),
                        (a, v) -> new PlaySoundAction(a.sound(), Math.max(0, Math.min(10, parseFloat(v, a.volume()))), a.pitch(), a.at(), a.hearers())),
                new Field<>("pitch (0.5-2)", Field.Kind.FLOAT, List.of(), a -> String.valueOf(a.pitch()),
                        (a, v) -> new PlaySoundAction(a.sound(), a.volume(), Math.max(0.5f, Math.min(2f, parseFloat(v, a.pitch()))), a.at(), a.hearers())),
                new Field<>("at", Field.Kind.ENUM, List.of("npc", "player"),
                        a -> a.at().name().toLowerCase(java.util.Locale.ROOT),
                        (a, v) -> new PlaySoundAction(a.sound(), a.volume(), a.pitch(),
                                PlaySoundAction.At.valueOf(v.toUpperCase(java.util.Locale.ROOT)), a.hearers())),
                new Field<>("heard by", Field.Kind.ENUM, List.of("everyone", "player"),
                        a -> a.hearers().name().toLowerCase(java.util.Locale.ROOT),
                        (a, v) -> new PlaySoundAction(a.sound(), a.volume(), a.pitch(), a.at(),
                                PlaySoundAction.Hearers.valueOf(v.toUpperCase(java.util.Locale.ROOT))))));
        action(ActionTypes.SET_POSE, "set npc pose", SetPoseAction::sitting, Form.of(
                new Field<>("pose (presets + your saved poses)", Field.Kind.ENUM, List.of("@poses"),
                        SetPoseAction::pose,
                        (a, v) -> switch (v) {
                            case "standing" -> SetPoseAction.standing();
                            case "sitting" -> SetPoseAction.sitting();
                            case "custom" -> new SetPoseAction("custom", net.ledok.npcsld.npc.NpcPose.STANDING);
                            default -> PoseLibrary.load(v).map(pz -> new SetPoseAction(v, pz)).orElse(a);
                        })));
        action(ActionTypes.OPEN_DIALOG, "open dialog", () -> new OpenDialogAction(ResourceLocation.fromNamespaceAndPath("world", "other")), Form.of(
                new Field<>("dialog id", Field.Kind.RESOURCE, List.of("@dialogs"), a -> a.dialog().toString(),
                        (a, v) -> Optional.ofNullable(ResourceLocation.tryParse(v)).map(OpenDialogAction::new).orElse(a))));
        action(ActionTypes.TELEPORT, "teleport", () -> new TeleportAction(TeleportAction.Target.PLAYER, 0, 64, 0), Form.of(
                new Field<>("who", Field.Kind.ENUM, List.of("player", "npc"),
                        a -> a.target().name().toLowerCase(java.util.Locale.ROOT),
                        (a, v) -> new TeleportAction(TeleportAction.Target.valueOf(v.toUpperCase(java.util.Locale.ROOT)), a.x(), a.y(), a.z())),
                new Field<>("x", Field.Kind.FLOAT, List.of(), a -> String.valueOf(a.x()), (a, v) -> new TeleportAction(a.target(), Parse.doubleOr(v, a.x()), a.y(), a.z())),
                new Field<>("y", Field.Kind.FLOAT, List.of(), a -> String.valueOf(a.y()), (a, v) -> new TeleportAction(a.target(), a.x(), Parse.doubleOr(v, a.y()), a.z())),
                new Field<>("z", Field.Kind.FLOAT, List.of(), a -> String.valueOf(a.z()), (a, v) -> new TeleportAction(a.target(), a.x(), a.y(), Parse.doubleOr(v, a.z())))));
        action(ActionTypes.XP, "give/take xp", () -> new XpAction(1, XpAction.Unit.LEVELS), Form.of(
                new Field<>("amount (negative = take)", Field.Kind.INT, List.of(), a -> String.valueOf(a.amount()),
                        (a, v) -> new XpAction(Parse.intOr(v, a.amount()), a.unit())),
                new Field<>("unit", Field.Kind.ENUM, List.of("points", "levels"),
                        a -> a.unit().name().toLowerCase(java.util.Locale.ROOT),
                        (a, v) -> new XpAction(a.amount(), XpAction.Unit.valueOf(v.toUpperCase(java.util.Locale.ROOT))))));
        action(ActionTypes.HEAL, "heal / damage %", () -> new HealAction(HealAction.Mode.HEAL, 50, HealAction.Of.MAX_HP), Form.of(
                new Field<>("do", Field.Kind.ENUM, List.of("heal", "damage"),
                        a -> a.mode().name().toLowerCase(java.util.Locale.ROOT),
                        (a, v) -> new HealAction(HealAction.Mode.valueOf(v.toUpperCase(java.util.Locale.ROOT)), a.percent(), a.of())),
                new Field<>("percent (damage ignores armor; 100% of current hp kills)", Field.Kind.FLOAT, List.of(),
                        a -> String.valueOf(a.percent()),
                        (a, v) -> new HealAction(a.mode(), parseFloat(v, a.percent()), a.of())),
                new Field<>("of", Field.Kind.ENUM, List.of("max_hp", "current_hp"),
                        a -> a.of().name().toLowerCase(java.util.Locale.ROOT),
                        (a, v) -> new HealAction(a.mode(), a.percent(), HealAction.Of.valueOf(v.toUpperCase(java.util.Locale.ROOT))))));
        action(ActionTypes.CLEAR_ITEM, "clear item", () -> new ClearItemAction(
                        com.mojang.datafixers.util.Either.right(BuiltInRegistries.ITEM.wrapAsHolder(Items.CARROT)), 1, false, Optional.empty(),
                        ClearItemAction.Destination.DESTROY), Form.of(
                new Field<>("item (or #tag)", Field.Kind.ITEM, List.of(), ClearItemAction::itemString,
                        (a, v) -> ItemCondition.parseItem(v.trim())
                                .map(e -> new ClearItemAction(e, a.count(), a.matchData(), a.data(), a.to())).orElse(a)),
                new Field<>("count", Field.Kind.INT, List.of(), a -> String.valueOf(a.count()),
                        (a, v) -> new ClearItemAction(a.item(), Math.max(1, Parse.intOr(v, a.count())), a.matchData(), a.data(), a.to())),
                new Field<>("only with matching item data", Field.Kind.BOOL, List.of(), a -> String.valueOf(a.matchData()),
                        (a, v) -> new ClearItemAction(a.item(), a.count(), Boolean.parseBoolean(v), a.data(), a.to())),
                new Field<>("removed items go to (destroy = like /clear)", Field.Kind.ENUM, List.of("destroy", "drop"),
                        a -> net.ledok.npcsld.util.Codecs.key(a.to()),
                        (a, v) -> new ClearItemAction(a.item(), a.count(), a.matchData(), a.data(),
                                ClearItemAction.Destination.valueOf(v.toUpperCase(java.util.Locale.ROOT)))),
                new Field<>("data (picker fills it; JSON patch)", Field.Kind.JSON, List.of(),
                        a -> a.data().map(Forms::patchToJson).orElse(""),
                        (a, v) -> new ClearItemAction(a.item(), a.count(), a.matchData(), patchFromJson(v), a.to()))));
        action(ActionTypes.MESSAGE, "message", () -> new MessageAction(net.minecraft.network.chat.Component.literal("Hello, {player}!"), MessageAction.Display.CHAT), Form.of(
                new Field<>("text", Field.Kind.COMPONENT, List.of(),
                        a -> toJson(net.minecraft.network.chat.ComponentSerialization.CODEC, a.text()),
                        (a, v) -> fromJson(net.minecraft.network.chat.ComponentSerialization.CODEC, v)
                                .map(c -> new MessageAction(c, a.display())).orElse(a)),
                new Field<>("show as", Field.Kind.ENUM, List.of("chat", "actionbar", "title"),
                        a -> a.display().name().toLowerCase(java.util.Locale.ROOT),
                        (a, v) -> new MessageAction(a.text(), MessageAction.Display.valueOf(v.toUpperCase(java.util.Locale.ROOT))))));
        action(ActionTypes.ADVANCEMENT, "advancement", () -> new AdvancementAction(ResourceLocation.withDefaultNamespace("story/mine_stone"), false), Form.of(
                new Field<>("advancement", Field.Kind.RESOURCE, List.of("@advancements"), a -> a.advancement().toString(),
                        (a, v) -> Optional.ofNullable(ResourceLocation.tryParse(v)).map(rl -> new AdvancementAction(rl, a.revoke())).orElse(a)),
                new Field<>("mode", Field.Kind.ENUM, List.of("grant", "revoke"),
                        a -> a.revoke() ? "revoke" : "grant",
                        (a, v) -> new AdvancementAction(a.advancement(), v.equals("revoke")))));
        action(ActionTypes.FLAG, "flag", () -> new FlagOpAction(FlagOpAction.Op.SET, "flag", "true"), Form.of(
                new Field<>("operation", Field.Kind.ENUM, List.of("set", "add", "subtract", "clear"),
                        a -> a.op().name().toLowerCase(java.util.Locale.ROOT),
                        (a, v) -> new FlagOpAction(FlagOpAction.Op.valueOf(v.toUpperCase(java.util.Locale.ROOT)), a.key(), a.value())),
                new Field<>("key", Field.Kind.TEXT, List.of(), FlagOpAction::key, (a, v) -> new FlagOpAction(a.op(), v, a.value())),
                new Field<>("value (number for add/subtract)", Field.Kind.TEXT, List.of(), FlagOpAction::value, (a, v) -> new FlagOpAction(a.op(), a.key(), v))));

        condition(ConditionTypes.TIME, "time of day", () -> new TimeCondition(0, 12000), Form.of(
                new Field<>("from (0-23999 · 13000 = night)", Field.Kind.INT, List.of(), c -> String.valueOf(c.from()),
                        (c, v) -> new TimeCondition(clamp24k(Parse.intOr(v, c.from())), c.to())),
                new Field<>("to (from > to wraps midnight)", Field.Kind.INT, List.of(), c -> String.valueOf(c.to()),
                        (c, v) -> new TimeCondition(c.from(), clamp24k(Parse.intOr(v, c.to()))))));
        condition(ConditionTypes.WEATHER, "weather", () -> new WeatherCondition(WeatherCondition.Kind.RAIN), Form.of(
                new Field<>("weather", Field.Kind.ENUM, List.of("clear", "rain", "thunder"),
                        c -> c.kind().name().toLowerCase(java.util.Locale.ROOT),
                        (c, v) -> new WeatherCondition(WeatherCondition.Kind.valueOf(v.toUpperCase(java.util.Locale.ROOT))))));
        condition(ConditionTypes.BIOME, "biome", () -> new BiomeCondition("minecraft:plains"), Form.of(
                new Field<>("biome (or #tag)", Field.Kind.RESOURCE, List.of("@biomes"), BiomeCondition::biome,
                        (c, v) -> new BiomeCondition(v.trim()))));
        condition(ConditionTypes.DIMENSION, "dimension", () -> new DimensionCondition(ResourceLocation.withDefaultNamespace("overworld")), Form.of(
                new Field<>("dimension", Field.Kind.RESOURCE, List.of("@dimensions"), c -> c.dimension().toString(),
                        (c, v) -> Optional.ofNullable(ResourceLocation.tryParse(v)).map(DimensionCondition::new).orElse(c))));
        condition(ConditionTypes.XP_LEVEL, "xp level", () -> new XpLevelCondition(30, Integer.MAX_VALUE), Form.of(
                new Field<>("min level", Field.Kind.INT, List.of(), c -> String.valueOf(c.min()),
                        (c, v) -> new XpLevelCondition(Parse.intOr(v, c.min()), c.max())),
                new Field<>("max level (empty-ish = no cap)", Field.Kind.INT, List.of(),
                        c -> c.max() == Integer.MAX_VALUE ? "" : String.valueOf(c.max()),
                        (c, v) -> new XpLevelCondition(c.min(), v.isBlank() ? Integer.MAX_VALUE : Parse.intOr(v, c.max())))));
        condition(ConditionTypes.SCOREBOARD, "scoreboard value", () -> new ScoreboardCondition("objective", 1, Integer.MAX_VALUE), Form.of(
                new Field<>("objective", Field.Kind.TEXT, List.of(), ScoreboardCondition::objective,
                        (c, v) -> new ScoreboardCondition(v.trim(), c.min(), c.max())),
                new Field<>("min", Field.Kind.INT, List.of(), c -> String.valueOf(c.min()),
                        (c, v) -> new ScoreboardCondition(c.objective(), Parse.intOr(v, c.min()), c.max())),
                new Field<>("max (empty = no cap)", Field.Kind.INT, List.of(),
                        c -> c.max() == Integer.MAX_VALUE ? "" : String.valueOf(c.max()),
                        (c, v) -> new ScoreboardCondition(c.objective(), c.min(), v.isBlank() ? Integer.MAX_VALUE : Parse.intOr(v, c.max())))));
        condition(ConditionTypes.EQUIPMENT, "equipment / held item", () -> new EquipmentCondition(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                        com.mojang.datafixers.util.Either.right(BuiltInRegistries.ITEM.wrapAsHolder(Items.IRON_SWORD))), Form.of(
                new Field<>("slot", Field.Kind.ENUM, List.of("mainhand", "offhand", "head", "chest", "legs", "feet"),
                        c -> c.slot().getName(),
                        (c, v) -> new EquipmentCondition(net.minecraft.world.entity.EquipmentSlot.byName(v), c.item())),
                new Field<>("item (or #tag)", Field.Kind.ITEM, List.of(), EquipmentCondition::itemString,
                        (c, v) -> ItemCondition.parseItem(v.trim()).map(e -> new EquipmentCondition(c.slot(), e)).orElse(c))));
        condition(ConditionTypes.ATTRIBUTE, "attribute value", () -> new AttributeCondition(ResourceLocation.withDefaultNamespace("generic.max_health"), 20, Double.MAX_VALUE), Form.of(
                new Field<>("attribute", Field.Kind.RESOURCE, List.of("@attributes"), c -> c.attribute().toString(),
                        (c, v) -> new AttributeCondition(Optional.ofNullable(ResourceLocation.tryParse(v.trim())).orElse(c.attribute()), c.min(), c.max())),
                new Field<>("min (empty = no minimum)", Field.Kind.FLOAT, List.of(), c -> c.min() == -Double.MAX_VALUE ? "" : num(c.min()),
                        (c, v) -> new AttributeCondition(c.attribute(), v.isBlank() ? -Double.MAX_VALUE : Parse.doubleOr(v, c.min()), c.max())),
                new Field<>("max (empty = no maximum)", Field.Kind.FLOAT, List.of(), c -> c.max() == Double.MAX_VALUE ? "" : num(c.max()),
                        (c, v) -> new AttributeCondition(c.attribute(), c.min(), v.isBlank() ? Double.MAX_VALUE : Parse.doubleOr(v, c.max())))));
        condition(ConditionTypes.TALKING, "is talking to NPC", () -> new TalkingCondition(TalkingCondition.Scope.THIS_NPC), Form.of(
                new Field<>("who they must be talking to", Field.Kind.ENUM, List.of("this npc", "any npc"),
                        c -> c.scope() == TalkingCondition.Scope.ANY_NPC ? "any npc" : "this npc",
                        (c, v) -> new TalkingCondition(v.startsWith("any") ? TalkingCondition.Scope.ANY_NPC : TalkingCondition.Scope.THIS_NPC))));
        condition(ConditionTypes.MENU_OPEN, "screen / menu open", () -> new MenuOpenCondition(Optional.empty()), Form.of(
                new Field<>("menu (empty = any container screen)", Field.Kind.RESOURCE, List.of("@menus"),
                        c -> c.menu().map(ResourceLocation::toString).orElse(""),
                        (c, v) -> new MenuOpenCondition(v.isBlank() ? Optional.empty()
                                : Optional.ofNullable(ResourceLocation.tryParse(v.trim()))))));
        condition(ConditionTypes.USING_ITEM, "using item (holding RMB)", () -> new UsingItemCondition(Optional.empty(), 1), Form.of(
                new Field<>("item or #tag (empty = any)", Field.Kind.ITEM, List.of(), UsingItemCondition::itemString,
                        (c, v) -> v.isBlank() ? new UsingItemCondition(Optional.empty(), c.minTicks())
                                : ItemCondition.parseItem(v.trim()).map(e -> new UsingItemCondition(Optional.of(e), c.minTicks())).orElse(c)),
                new Field<>("held for at least (ticks)", Field.Kind.INT, List.of(), c -> String.valueOf(c.minTicks()),
                        (c, v) -> new UsingItemCondition(c.item(), Math.max(1, Parse.intOr(v, c.minTicks()))))));
        // Instant uses (eye of ender, snowball) never enter the held-right-click state; this one reads
        // the vanilla "items used" statistic instead, which such items award the moment the use lands.
        condition(ConditionTypes.ITEM_USED, "used items (thrown / eaten / fired)", () -> new ItemUsedCondition(
                        com.mojang.datafixers.util.Either.right(BuiltInRegistries.ITEM.wrapAsHolder(net.minecraft.world.item.Items.ENDER_EYE)), 1), Form.of(
                new Field<>("item (or #tag)", Field.Kind.ITEM, List.of(), ItemUsedCondition::itemString,
                        (c, v) -> ItemCondition.parseItem(v.trim()).map(e -> new ItemUsedCondition(e, c.amount())).orElse(c)),
                new Field<>("amount (in a Wait For: from when it starts)", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.amount()),
                        (c, v) -> new ItemUsedCondition(c.item(), Math.max(1, Parse.intOr(v, c.amount()))))));
        condition(ConditionTypes.TALKED_AGAIN, "talked to the NPC again", TalkedAgainCondition::new, Form.of());
        condition(ConditionTypes.NPC_DISTANCE, "distance to the NPC", () -> NpcDistanceCondition.within(8), Form.of(
                new Field<>("at least blocks (empty = no minimum)", Field.Kind.FLOAT, List.of(),
                        c -> c.min() <= 0 ? "" : num(c.min()),
                        (c, v) -> new NpcDistanceCondition(v.isBlank() ? 0 : Math.max(0, Math.min(1024, Parse.doubleOr(v, c.min()))), c.max())),
                new Field<>("at most blocks (empty = no maximum)", Field.Kind.FLOAT, List.of(),
                        c -> c.max() == Double.MAX_VALUE ? "" : num(c.max()),
                        (c, v) -> new NpcDistanceCondition(c.min(), v.isBlank() ? Double.MAX_VALUE : Math.max(0, Parse.doubleOr(v, c.max()))))));
        condition(ConditionTypes.KEY, "key pressed / held (client)", () -> new KeyCondition("key.inventory", 1), Form.of(
                new Field<>("key binding", Field.Kind.RESOURCE, List.of("@keys"), KeyCondition::key,
                        (c, v) -> new KeyCondition(v.trim(), c.heldTicks())),
                new Field<>("held for at least (ticks, 1 = a press)", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.heldTicks()),
                        (c, v) -> new KeyCondition(c.key(), Math.max(1, Parse.intOr(v, c.heldTicks()))))));
        condition(ConditionTypes.PART_SHOWN, "screen part shown (client)", () -> new net.ledok.npcsld.dialog.condition.PartShownCondition(
                        net.ledok.vectorlib.client.presentation.Spotlight.parts().stream().findFirst()
                                .map(net.ledok.vectorlib.client.presentation.Spotlight.Part::id).orElse("mymod:screen/part")), Form.of(
                new Field<>("screen part (a mod's named part)", Field.Kind.RESOURCE, List.of("@ui_parts"),
                        net.ledok.npcsld.dialog.condition.PartShownCondition::part,
                        (c, v) -> new net.ledok.npcsld.dialog.condition.PartShownCondition(v.trim()))));
        condition(ConditionTypes.SCREEN_OPEN, "screen open (client)", () -> new ScreenOpenCondition("inventory"), Form.of(
                new Field<>("screen (empty = any screen at all)", Field.Kind.RESOURCE, List.of("@screens"),
                        ScreenOpenCondition::screen, (c, v) -> new ScreenOpenCondition(v.trim()))));
        condition(ConditionTypes.BLOCK_BROKEN, "broke blocks", () -> new BlockBrokenCondition(
                        com.mojang.datafixers.util.Either.right(BuiltInRegistries.BLOCK.wrapAsHolder(net.minecraft.world.level.block.Blocks.OAK_LOG)), 1), Form.of(
                new Field<>("block (or #tag)", Field.Kind.RESOURCE, List.of("@blocks"), BlockBrokenCondition::blockString,
                        (c, v) -> BlockBrokenCondition.parseOrError(v.trim()).result()
                                .map(e -> new BlockBrokenCondition(e, c.amount())).orElse(c)),
                new Field<>("amount (in a Wait For: from when it starts)", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.amount()),
                        (c, v) -> new BlockBrokenCondition(c.block(), Math.max(1, Parse.intOr(v, c.amount()))))));
        condition(ConditionTypes.ENTITY_KILLED, "killed entities", () -> new EntityKilledCondition(
                        com.mojang.datafixers.util.Either.right(BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(net.minecraft.world.entity.EntityType.ZOMBIE)), 1), Form.of(
                new Field<>("entity (or #tag)", Field.Kind.RESOURCE, List.of("@entity_types"), EntityKilledCondition::entityString,
                        (c, v) -> EntityKilledCondition.parseOrError(v.trim()).result()
                                .map(e -> new EntityKilledCondition(e, c.amount())).orElse(c)),
                new Field<>("amount (in a Wait For: from when it starts)", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.amount()),
                        (c, v) -> new EntityKilledCondition(c.entity(), Math.max(1, Parse.intOr(v, c.amount()))))));
        condition(ConditionTypes.DAMAGE_DEALT, "dealt damage (wait for only)",
                () -> new DamageDealtCondition(Optional.empty(), 20), Form.of(
                new Field<>("to entity or #tag (empty = anything)", Field.Kind.RESOURCE, List.of("@entity_types"),
                        DamageDealtCondition::entityString,
                        (c, v) -> v.isBlank() ? new DamageDealtCondition(Optional.empty(), c.hp())
                                : EntityKilledCondition.parseOrError(v.trim()).result()
                                        .map(e -> new DamageDealtCondition(Optional.of(e), c.hp())).orElse(c)),
                new Field<>("hp (1 heart = 2), counted after armor from when the wait starts", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.hp()),
                        (c, v) -> new DamageDealtCondition(c.entity(), Math.max(1, Parse.intOr(v, c.hp()))))));
        action(ActionTypes.CLOSE_SCREEN, "close open screen", CloseScreenAction::new, Form.of());
    }

    private static int clamp24k(int v) { return Math.max(0, Math.min(23999, v)); }

    private static String num(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }

    public static List<ConditionType<?>> conditionTypes() { return new ArrayList<>(ConditionTypes.REGISTRY.all()); }

    public static List<ActionType<?>> actionTypes() {
        return new ArrayList<>(ActionTypes.REGISTRY.all());
    }

    // ---------------------------------------------------------------- picked-stack support

    /** Applies a stack picked from the player's inventory (item + its data components) to a value. */
    public interface StackApply { Object apply(Object value, net.minecraft.world.item.ItemStack stack); }

    private static final Map<Object, StackApply> STACK_APPLY = new HashMap<>();

    static {
        STACK_APPLY.put(ConditionTypes.ITEM, (v, s) -> {
            ItemCondition c = (ItemCondition) v;
            return new ItemCondition(BuiltInRegistries.ITEM.wrapAsHolder(s.getItem()), c.count(), c.matchData(), safePatch(s));
        });
        STACK_APPLY.put(ActionTypes.GIVE_ITEM, (v, s) -> {
            GiveItemAction a = (GiveItemAction) v;
            return new GiveItemAction(BuiltInRegistries.ITEM.wrapAsHolder(s.getItem()), a.count(), safePatch(s), a.powerLevel());
        });
        STACK_APPLY.put(ActionTypes.CLEAR_ITEM, (v, s) -> {
            ClearItemAction a = (ClearItemAction) v;
            return new ClearItemAction(com.mojang.datafixers.util.Either.right(BuiltInRegistries.ITEM.wrapAsHolder(s.getItem())),
                    a.count(), a.matchData(), safePatch(s), a.to());
        });
    }

    /** How a picked stack applies to values of this condition/action type, or null when only the id is used. */
    public static StackApply stackApply(Object typeKey) { return STACK_APPLY.get(typeKey); }

    /** Types whose item field also accepts {@code #tag} ids (the picker then offers item tags too). */
    public static boolean supportsTags(Object typeKey) {
        return typeKey == ConditionTypes.ITEM || typeKey == ConditionTypes.EQUIPMENT || typeKey == ActionTypes.CLEAR_ITEM;
    }

    private static final com.google.gson.Gson COMPACT = new com.google.gson.Gson();

    /** Compact (single-line) JSON: text fields have no line wrapping, newlines would render as boxes. */
    public static String patchToJson(net.minecraft.core.component.DataComponentPatch patch) {
        return net.minecraft.core.component.DataComponentPatch.CODEC.encodeStart(DialogManager.ops(), patch)
                .result().map(COMPACT::toJson).orElse("");
    }

    public static Optional<net.minecraft.core.component.DataComponentPatch> patchFromJson(String json) {
        if (json.isBlank()) return Optional.empty();
        return fromJson(net.minecraft.core.component.DataComponentPatch.CODEC, json)
                .filter(p -> !p.isEmpty());
    }

    /**
     * The stack's component patch, dropping any component that cannot be written as plain JSON (some
     * registry-bound components would otherwise make the dialog file unsaveable). {@code custom_data} —
     * the quest-tag case — always survives.
     */
    public static Optional<net.minecraft.core.component.DataComponentPatch> safePatch(net.minecraft.world.item.ItemStack stack) {
        var patch = stack.getComponentsPatch();
        if (patch.isEmpty()) return Optional.empty();
        if (net.minecraft.core.component.DataComponentPatch.CODEC.encodeStart(DialogManager.ops(), patch).result().isPresent()) {
            return Optional.of(patch);
        }
        var builder = net.minecraft.core.component.DataComponentPatch.builder();
        for (var e : patch.entrySet()) {
            var single = net.minecraft.core.component.DataComponentPatch.builder();
            putEntry(single, e);
            if (net.minecraft.core.component.DataComponentPatch.CODEC.encodeStart(DialogManager.ops(), single.build()).result().isPresent()) {
                putEntry(builder, e);
            }
        }
        var filtered = builder.build();
        return filtered.isEmpty() ? Optional.empty() : Optional.of(filtered);
    }

    @SuppressWarnings("unchecked")
    private static void putEntry(net.minecraft.core.component.DataComponentPatch.Builder b,
                                 Map.Entry<net.minecraft.core.component.DataComponentType<?>, Optional<?>> e) {
        if (e.getValue().isEmpty()) b.remove(e.getKey());
        else b.set((net.minecraft.core.component.DataComponentType<Object>) e.getKey(), e.getValue().get());
    }
}
