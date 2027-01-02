package net.ledok.npcsld.mixin;

import net.ledok.npcsld.NpcsLd;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A player leaves: on the server thread, still in the list, and their file about to be written. NeoForge fires its logout
 * event here. Fabric API's {@code ServerPlayConnectionEvents.DISCONNECT} comes from the network thread when a connection
 * drops, next to the tick that works with the same conversations and quests.
 */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Inject(method = "remove", at = @At("HEAD"))
    private void npcsLd$playerLeaves(ServerPlayer player, CallbackInfo ci) { NpcsLd.onPlayerLeaves(player); }
}
