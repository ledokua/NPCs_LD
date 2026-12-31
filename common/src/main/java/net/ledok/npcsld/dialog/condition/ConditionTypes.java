package net.ledok.npcsld.dialog.condition;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.TypeRegistry;
import net.minecraft.resources.ResourceLocation;

import java.util.Collection;

/** Built-in condition types (v1 set). */
public final class ConditionTypes {
    public static final TypeRegistry<ConditionType<?>, Condition> REGISTRY =
            new TypeRegistry<>("condition", ConditionType::codec, Condition::type);

    public static final ConditionType<PlayerHealthCondition> PLAYER_HEALTH = register("player_health", new ConditionType<>(PlayerHealthCondition.CODEC));
    public static final ConditionType<AdvancementCondition> ADVANCEMENT = register("advancement", new ConditionType<>(AdvancementCondition.CODEC));
    public static final ConditionType<FlagCondition> FLAG = register("flag", new ConditionType<>(FlagCondition.CODEC));
    public static final ConditionType<ItemCondition> ITEM = register("item", new ConditionType<>(ItemCondition.CODEC));
    public static final ConditionType<PermissionCondition> PERMISSION = register("permission", new ConditionType<>(PermissionCondition.CODEC));
    public static final ConditionType<TimeCondition> TIME = register("time", new ConditionType<>(TimeCondition.CODEC));
    public static final ConditionType<WeatherCondition> WEATHER = register("weather", new ConditionType<>(WeatherCondition.CODEC));
    public static final ConditionType<BiomeCondition> BIOME = register("biome", new ConditionType<>(BiomeCondition.CODEC));
    public static final ConditionType<DimensionCondition> DIMENSION = register("dimension", new ConditionType<>(DimensionCondition.CODEC));
    public static final ConditionType<XpLevelCondition> XP_LEVEL = register("xp_level", new ConditionType<>(XpLevelCondition.CODEC));
    public static final ConditionType<ScoreboardCondition> SCOREBOARD = register("scoreboard", new ConditionType<>(ScoreboardCondition.CODEC));
    public static final ConditionType<EquipmentCondition> EQUIPMENT = register("equipment", new ConditionType<>(EquipmentCondition.CODEC));
    public static final ConditionType<TalkingCondition> TALKING = register("talking", new ConditionType<>(TalkingCondition.CODEC));
    public static final ConditionType<AttributeCondition> ATTRIBUTE = register("attribute", new ConditionType<>(AttributeCondition.CODEC));
    public static final ConditionType<MenuOpenCondition> MENU_OPEN = register("menu_open", new ConditionType<>(MenuOpenCondition.CODEC));
    public static final ConditionType<UsingItemCondition> USING_ITEM = register("using_item", new ConditionType<>(UsingItemCondition.CODEC));
    public static final ConditionType<TalkedAgainCondition> TALKED_AGAIN = register("talked_again", new ConditionType<>(TalkedAgainCondition.CODEC));
    public static final ConditionType<NpcDistanceCondition> NPC_DISTANCE = register("npc_distance", new ConditionType<>(NpcDistanceCondition.CODEC));
    public static final ConditionType<KeyCondition> KEY = register("key", new ConditionType<>(KeyCondition.CODEC));
    public static final ConditionType<ScreenOpenCondition> SCREEN_OPEN = register("screen_open", new ConditionType<>(ScreenOpenCondition.CODEC));
    public static final ConditionType<PartShownCondition> PART_SHOWN = register("part_shown", new ConditionType<>(PartShownCondition.CODEC));
    public static final ConditionType<BlockBrokenCondition> BLOCK_BROKEN = register("block_broken", new ConditionType<>(BlockBrokenCondition.CODEC));
    public static final ConditionType<EntityKilledCondition> ENTITY_KILLED = register("entity_killed", new ConditionType<>(EntityKilledCondition.CODEC));
    public static final ConditionType<ItemUsedCondition> ITEM_USED = register("item_used", new ConditionType<>(ItemUsedCondition.CODEC));
    public static final ConditionType<DamageDealtCondition> DAMAGE_DEALT = register("damage_dealt", new ConditionType<>(DamageDealtCondition.CODEC));
    public static final ConditionType<ReputationCondition> REPUTATION = register("reputation", new ConditionType<>(ReputationCondition.CODEC));
    public static final ConditionType<QuestCondition> QUEST = register("quest", new ConditionType<>(QuestCondition.CODEC));
    public static final ConditionType<NearCondition> NEAR = register("near", new ConditionType<>(NearCondition.CODEC));
    // Counted by quests alone (QuestCounter): objectives, not questions.
    public static final ConditionType<KillCondition> KILL = register("kill", new ConditionType<>(KillCondition.CODEC));
    public static final ConditionType<HoldCondition> HOLD = register("hold", new ConditionType<>(HoldCondition.CODEC));
    public static final ConditionType<StashCondition> STASH = register("stash", new ConditionType<>(StashCondition.CODEC));
    public static final ConditionType<EventCondition> EVENT = register("event", new ConditionType<>(EventCondition.CODEC));

    private ConditionTypes() {}

    public static <C extends Condition> ConditionType<C> register(ResourceLocation id, ConditionType<C> type) {
        return REGISTRY.register(id, type);
    }

    private static <C extends Condition> ConditionType<C> register(String path, ConditionType<C> type) {
        return register(NpcsLd.id(path), type);
    }

    public static Collection<ConditionType<?>> all() { return REGISTRY.all(); }

    /** Forces class init so the built-ins are registered. */
    public static void bootstrap() {}
}
