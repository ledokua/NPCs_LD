package net.ledok.npcsld.util;

import net.minecraft.server.level.ServerPlayer;

/** Machines of other mods act through a player object of their own, often with their owner's name and id. */
public final class RealPlayers {
    private RealPlayers() {}

    /** Whether this is the player who is online, and not a machine in their name. */
    public static boolean is(ServerPlayer player) { return player.server.getPlayerList().getPlayer(player.getUUID()) == player; }
}
