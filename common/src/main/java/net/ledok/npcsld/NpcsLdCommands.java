package net.ledok.npcsld;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.GraphValidator;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.ledok.npcsld.dialog.runtime.DialogSessions;
import net.ledok.npcsld.dialog.runtime.EditorServer;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server commands. Loader glue registers them.
 * <pre>
 * /npcs_ld journal                     open one's own quest journal; for every player
 * /npcs_ld dialogs list | validate &lt;id&gt; | dump &lt;id&gt; | reload
 * /npcs_ld dialog pause|continue|end [player]   park / resume / kill a conversation
 * /npcs_ld talk &lt;id&gt; [player]          open a dialog without an NPC
 * /npcs_ld flags list|set|clear|reset [player] ...
 * </pre>
 * and what {@link NpcCommands} and {@link QuestCommands} add.
 */
public final class NpcsLdCommands {
    private static final SuggestionProvider<CommandSourceStack> DIALOG_IDS = (ctx, builder) ->
            SharedSuggestionProvider.suggestResource(DialogManager.get().graphs().keySet(), builder);

    private NpcsLdCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, net.minecraft.commands.CommandBuildContext buildContext) {
        dispatcher.register(Commands.literal(NpcsLd.MOD_ID)
                .then(Commands.literal("journal").requires(CommandSourceStack::isPlayer).executes(ctx -> {
                    net.ledok.npcsld.network.DialogNetwork.INSTANCE.sendToPlayer(ctx.getSource().getPlayerOrException(), new net.ledok.npcsld.network.JournalPayloads.Open());
                    return 1;
                }))
                .then(operators(NpcCommands.build()))
                .then(operators(QuestCommands.quests()))
                .then(operators(QuestCommands.reputations()))
                .then(operators(Commands.literal("dialogs"))
                        .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                        .then(Commands.literal("validate")
                                .then(Commands.argument("id", ResourceLocationArgument.id()).suggests(DIALOG_IDS)
                                        .executes(ctx -> validate(ctx.getSource(), ResourceLocationArgument.getId(ctx, "id")))))
                        .then(Commands.literal("dump")
                                .then(Commands.argument("id", ResourceLocationArgument.id()).suggests(DIALOG_IDS)
                                        .executes(ctx -> dump(ctx.getSource(), ResourceLocationArgument.getId(ctx, "id")))))
                        .then(Commands.literal("reload").executes(ctx -> {
                            DialogManager.get().reloadLocal();
                            net.ledok.npcsld.dialog.ServerLang.get().reloadLocal();
                            net.ledok.npcsld.quest.QuestHooks.reloadLocal();
                            ctx.getSource().sendSuccess(() -> Component.translatable("npcs_ld.cmd.dialogs.reloaded", DialogManager.get().graphs().size()), true);
                            return 1;
                        })))
                .then(operators(Commands.literal("editor"))
                        .then(Commands.argument("id", ResourceLocationArgument.id()).suggests(DIALOG_IDS)
                                .executes(ctx -> {
                                    EditorServer.open(ctx.getSource().getPlayerOrException(), ResourceLocationArgument.getId(ctx, "id"), null);
                                    return 1;
                                })))
                .then(operators(Commands.literal("dialog"))
                        .then(Commands.literal("pause")
                                .executes(ctx -> dialogPause(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> dialogPause(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
                        .then(Commands.literal("continue")
                                .executes(ctx -> dialogContinue(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> dialogContinue(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
                        .then(Commands.literal("end")
                                .executes(ctx -> dialogEnd(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> dialogEnd(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"))))))
                .then(operators(Commands.literal("talk"))
                        .then(Commands.argument("id", ResourceLocationArgument.id()).suggests(DIALOG_IDS)
                                .executes(ctx -> talk(ctx.getSource(), ResourceLocationArgument.getId(ctx, "id"),
                                        ctx.getSource().getPlayerOrException()))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> talk(ctx.getSource(), ResourceLocationArgument.getId(ctx, "id"),
                                                EntityArgument.getPlayer(ctx, "player"))))))
                .then(operators(Commands.literal("flags"))
                        .then(Commands.literal("list").executes(ctx -> flagsList(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> flagsList(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
                        .then(Commands.literal("set")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("key", StringArgumentType.word())
                                                .then(Commands.argument("value", StringArgumentType.greedyString())
                                                        .executes(ctx -> flagsSet(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"),
                                                                StringArgumentType.getString(ctx, "key"), StringArgumentType.getString(ctx, "value")))))))
                        .then(Commands.literal("clear")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("key", StringArgumentType.word())
                                                .executes(ctx -> flagsClear(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"),
                                                        StringArgumentType.getString(ctx, "key"))))))
                        .then(Commands.literal("reset")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> flagsReset(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))));
    }

    /** All but the journal is for those who run the server. */
    private static LiteralArgumentBuilder<CommandSourceStack> operators(LiteralArgumentBuilder<CommandSourceStack> command) {
        return command.requires(src -> src.hasPermission(2));
    }

    private static int dialogPause(CommandSourceStack src, ServerPlayer player) {
        if (!DialogSessions.pause(player)) {
            src.sendFailure(Component.translatable("npcs_ld.cmd.dialog.nothing_active", player.getGameProfile().getName()));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.dialog.paused", player.getGameProfile().getName()), true);
        return 1;
    }

    private static int dialogContinue(CommandSourceStack src, ServerPlayer player) {
        if (!DialogSessions.resumeParked(player)) {
            src.sendFailure(Component.translatable("npcs_ld.cmd.dialog.nothing_parked", player.getGameProfile().getName()));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.dialog.resumed", player.getGameProfile().getName()), true);
        return 1;
    }

    private static int dialogEnd(CommandSourceStack src, ServerPlayer player) {
        if (!DialogSessions.end(player)) {
            src.sendFailure(Component.translatable("npcs_ld.cmd.dialog.nothing_to_end", player.getGameProfile().getName()));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.dialog.ended", player.getGameProfile().getName()), true);
        return 1;
    }

    private static int talk(CommandSourceStack src, ResourceLocation id, ServerPlayer player) {
        if (DialogManager.get().graph(id) == null) {
            src.sendFailure(Component.translatable("npcs_ld.cmd.unknown_dialog", id.toString()));
            return 0;
        }
        DialogSessions.open(player, null, id);
        src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.talk.opened", id.toString(), player.getGameProfile().getName()), true);
        return 1;
    }

    private static int flagsList(CommandSourceStack src, ServerPlayer player) {
        var flags = PlayerFlagsData.get(src.getServer()).forPlayer(player.getUUID()).view();
        src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.flags.header", player.getGameProfile().getName(), flags.size()), false);
        flags.forEach((k, v) -> src.sendSuccess(() -> Component.literal("  " + k + " = " + v), false));
        return flags.size();
    }

    private static int flagsSet(CommandSourceStack src, ServerPlayer player, String key, String value) {
        PlayerFlagsData.get(src.getServer()).forPlayer(player.getUUID()).set(key, value);
        src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.flags.set", key, value, player.getGameProfile().getName()), true);
        return 1;
    }

    private static int flagsClear(CommandSourceStack src, ServerPlayer player, String key) {
        PlayerFlagsData.get(src.getServer()).forPlayer(player.getUUID()).clear(key);
        src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.flags.cleared", key, player.getGameProfile().getName()), true);
        return 1;
    }

    private static int flagsReset(CommandSourceStack src, ServerPlayer player) {
        PlayerFlagsData.get(src.getServer()).clearAll(player.getUUID());
        src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.flags.reset", player.getGameProfile().getName()), true);
        return 1;
    }

    private static int list(CommandSourceStack src) {
        var graphs = DialogManager.get().graphs();
        src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.dialogs.count", graphs.size()), false);
        graphs.forEach((id, g) -> {
            List<GraphValidator.Problem> p = DialogManager.get().problems(id);
            Component status = Component.translatable(p.isEmpty() ? "npcs_ld.cmd.dialogs.status.ok"
                    : GraphValidator.hasErrors(p) ? "npcs_ld.cmd.dialogs.status.errors" : "npcs_ld.cmd.dialogs.status.warnings");
            src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.dialogs.row",
                    id.toString(), g.nodes().size(), g.edges().size(), status).withStyle(p.isEmpty() ? ChatFormatting.GREEN : GraphValidator.hasErrors(p) ? ChatFormatting.RED : ChatFormatting.YELLOW), false);
        });
        return graphs.size();
    }

    private static int validate(CommandSourceStack src, ResourceLocation id) {
        DialogGraph g = DialogManager.get().graph(id);
        if (g == null) {
            src.sendFailure(Component.translatable("npcs_ld.cmd.unknown_dialog", id.toString()));
            return 0;
        }
        List<GraphValidator.Problem> problems = GraphValidator.validate(g);
        if (problems.isEmpty()) {
            src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.validate.ok", id.toString()).withStyle(ChatFormatting.GREEN), false);
            return 1;
        }
        for (GraphValidator.Problem p : problems) {
            src.sendSuccess(() -> Component.literal(p.toString()).withStyle(
                    p.severity() == GraphValidator.Severity.ERROR ? ChatFormatting.RED : ChatFormatting.YELLOW), false);
        }
        return GraphValidator.hasErrors(problems) ? 0 : 1;
    }

    private static int dump(CommandSourceStack src, ResourceLocation id) {
        DialogGraph g = DialogManager.get().graph(id);
        if (g == null) {
            src.sendFailure(Component.translatable("npcs_ld.cmd.unknown_dialog", id.toString()));
            return 0;
        }
        String json = DialogManager.toJson(g);
        NpcsLd.LOGGER.info("Dialog {} re-encoded:\n{}", id, json);
        DialogGraph again = DialogManager.fromJson(json);
        boolean same = DialogManager.toJson(again).equals(json);
        src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.dump.result", id.toString(), json.length(),
                Component.translatable(same ? "npcs_ld.cmd.dump.stable" : "npcs_ld.cmd.dump.unstable")).withStyle(same ? ChatFormatting.GREEN : ChatFormatting.RED), false);
        return same ? 1 : 0;
    }
}
