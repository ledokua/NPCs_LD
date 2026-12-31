package net.ledok.npcsld.dialog.action;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.TypeRegistry;
import net.minecraft.resources.ResourceLocation;

import java.util.Collection;

/** Built-in action types (v1 set). */
public final class ActionTypes {
    public static final TypeRegistry<ActionType<?>, Action> REGISTRY =
            new TypeRegistry<>("action", ActionType::codec, Action::type);

    public static final ActionType<RunCommandAction> RUN_COMMAND = register("run_command", new ActionType<>(RunCommandAction.CODEC));
    public static final ActionType<GiveItemAction> GIVE_ITEM = register("give_item", new ActionType<>(GiveItemAction.CODEC));
    public static final ActionType<CloseDialogAction> CLOSE_DIALOG = register("close_dialog", new ActionType<>(CloseDialogAction.CODEC));
    public static final ActionType<OpenDialogAction> OPEN_DIALOG = register("open_dialog", new ActionType<>(OpenDialogAction.CODEC));
    public static final ActionType<PlaySoundAction> PLAY_SOUND = register("play_sound", new ActionType<>(PlaySoundAction.CODEC));
    public static final ActionType<SetPoseAction> SET_POSE = register("set_pose", new ActionType<>(SetPoseAction.CODEC));
    public static final ActionType<TeleportAction> TELEPORT = register("teleport", new ActionType<>(TeleportAction.CODEC));
    public static final ActionType<XpAction> XP = register("xp", new ActionType<>(XpAction.CODEC));
    // Renamed from "take_item": both ids decode, the later "clear_item" registration is what saves write.
    public static final ActionType<ClearItemAction> CLEAR_ITEM = register("clear_item",
            register("take_item", new ActionType<>(ClearItemAction.CODEC)));
    public static final ActionType<MessageAction> MESSAGE = register("message", new ActionType<>(MessageAction.CODEC));
    public static final ActionType<AdvancementAction> ADVANCEMENT = register("advancement", new ActionType<>(AdvancementAction.CODEC));
    public static final ActionType<FlagOpAction> FLAG = register("flag", new ActionType<>(FlagOpAction.CODEC));
    public static final ActionType<CloseScreenAction> CLOSE_SCREEN = register("close_screen", new ActionType<>(CloseScreenAction.CODEC));
    public static final ActionType<HealAction> HEAL = register("heal", new ActionType<>(HealAction.CODEC));
    public static final ActionType<ReputationAction> REPUTATION = register("reputation", new ActionType<>(ReputationAction.CODEC));
    public static final ActionType<QuestAction> QUEST = register("quest", new ActionType<>(QuestAction.CODEC));
    public static final ActionType<QuestDeliverAction> QUEST_DELIVER = register("quest_deliver", new ActionType<>(QuestDeliverAction.CODEC));
    public static final ActionType<QuestEventAction> QUEST_EVENT = register("quest_event", new ActionType<>(QuestEventAction.CODEC));

    private ActionTypes() {}

    public static <A extends Action> ActionType<A> register(ResourceLocation id, ActionType<A> type) {
        return REGISTRY.register(id, type);
    }

    private static <A extends Action> ActionType<A> register(String path, ActionType<A> type) {
        return register(NpcsLd.id(path), type);
    }

    public static Collection<ActionType<?>> all() { return REGISTRY.all(); }

    public static void bootstrap() {}
}
