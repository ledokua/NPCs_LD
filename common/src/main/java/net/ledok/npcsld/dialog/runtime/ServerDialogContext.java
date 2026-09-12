package net.ledok.npcsld.dialog.runtime;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.DialogFlags;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.ledok.npcsld.util.Placeholders;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/** {@link DialogContext} backed by a live {@link DialogSession}. */
final class ServerDialogContext implements DialogContext {
    private final DialogSession session;
    private final DialogFlags flags;

    ServerDialogContext(DialogSession session) {
        this.session = session;
        this.flags = PlayerFlagsData.get(session.player().server).forPlayer(session.player().getUUID());
    }

    @Override public ServerPlayer player() { return session.player(); }
    @Override public @Nullable Entity npc() { return session.npc(); }
    @Override public DialogFlags flags() { return flags; }

    @Override
    public void runCommand(String command, RunAs runAs, int permissionLevel) {
        ServerPlayer player = session.player();
        var server = player.server;
        CommandSourceStack source = switch (runAs) {
            case PLAYER -> player.createCommandSourceStack();
            case NPC -> session.npc() != null
                    ? session.npc().createCommandSourceStack()
                    : server.createCommandSourceStack().withLevel(player.serverLevel()).withPosition(player.position());
            case SERVER -> server.createCommandSourceStack().withLevel(player.serverLevel()).withPosition(player.position());
        };
        source = source.withPermission(permissionLevel).withSuppressedOutput();
        String cmd = Placeholders.apply(command.startsWith("/") ? command.substring(1) : command, player, session.npc());
        try {
            server.getCommands().performPrefixedCommand(source, cmd);
        } catch (Exception e) {
            NpcsLd.LOGGER.error("Dialog command failed for {}: /{}", player.getGameProfile().getName(), cmd, e);
            reportCommandFailure(player, cmd, e.getMessage());
        }
    }

    /** Surface command failures to people who can fix them, not just the log. */
    private static void reportCommandFailure(ServerPlayer player, String cmd, String error) {
        if (player.hasPermissions(2)) {
            player.sendSystemMessage(Component.literal("[NPCs_LD] dialog command failed: /" + cmd + " — " + error)
                    .withStyle(ChatFormatting.RED));
        }
    }

    @Override public void closeDialog() { session.requestClose(); }
    @Override public void openDialog(ResourceLocation dialogId) { session.requestOpen(dialogId); }
}
