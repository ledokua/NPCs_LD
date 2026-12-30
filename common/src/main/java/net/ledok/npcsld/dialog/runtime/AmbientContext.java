package net.ledok.npcsld.dialog.runtime;

import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.DialogFlags;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.ledok.npcsld.reputation.Reputations;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * A read-only {@link DialogContext} for evaluating conditions outside a conversation — used to test a
 * {@link net.ledok.npcsld.dialog.node.BubbleNode}'s {@code visible} input for each nearby player. Anything
 * that would change the world (commands, opening or closing dialogs) does nothing here.
 *
 * @param own whose reputation is meant when none is named, for an NPC that is known but not loaded
 */
public record AmbientContext(ServerPlayer player, @Nullable Entity npc, Supplier<Optional<ResourceLocation>> own) implements DialogContext {
    public AmbientContext(ServerPlayer player, @Nullable Entity npc) { this(player, npc, () -> Reputations.own(npc)); }

    @Override
    public Optional<ResourceLocation> reputation() { return own.get(); }

    @Override
    public DialogFlags flags() { return PlayerFlagsData.get(player.server).forPlayer(player.getUUID()); }

    @Override public void runCommand(String command, RunAs runAs, int permissionLevel) {}
    @Override public void closeDialog() {}
    @Override public void openDialog(ResourceLocation dialogId) {}
}
