package net.ledok.npcsld.dialog.runtime;

import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.DialogFlags;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * A read-only {@link DialogContext} for evaluating conditions outside a conversation — used to test a
 * {@link net.ledok.npcsld.dialog.node.BubbleNode}'s {@code visible} input for each nearby player. Anything
 * that would change the world (commands, opening or closing dialogs) does nothing here.
 */
public record AmbientContext(ServerPlayer player, @Nullable Entity npc) implements DialogContext {
    @Override
    public DialogFlags flags() { return PlayerFlagsData.get(player.server).forPlayer(player.getUUID()); }

    @Override public void runCommand(String command, RunAs runAs, int permissionLevel) {}
    @Override public void closeDialog() {}
    @Override public void openDialog(ResourceLocation dialogId) {}
}
