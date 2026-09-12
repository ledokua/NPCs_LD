package net.ledok.npcsld.network;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.util.ServiceLoader;

/** Loader-specific packet sending; payload definitions are shared. */
public interface DialogNetwork {
    DialogNetwork INSTANCE = ServiceLoader.load(DialogNetwork.class).findFirst()
            .orElseThrow(() -> new IllegalStateException("No DialogNetwork service"));

    void sendToPlayer(ServerPlayer player, CustomPacketPayload payload);

    void sendToServer(CustomPacketPayload payload);
}
