package net.ledok.npcsld.api;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Told after a player's reputation moved, whoever moved it. To change one, use {@code Reputations.add}. */
public final class ReputationEvents {
    private ReputationEvents() {}

    @FunctionalInterface
    public interface Changed {
        void onChanged(ServerPlayer player, ResourceLocation reputation, int before, int after);
    }

    public static final List<Changed> CHANGED = new CopyOnWriteArrayList<>();

    public static void fireChanged(ServerPlayer player, ResourceLocation reputation, int before, int after) {
        for (Changed l : CHANGED) l.onChanged(player, reputation, before, after);
    }
}
