package net.ledok.npcsld.api;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Told after something happened to a player's quest, whoever did it: a dialog, a command, the clock, another mod. */
public final class QuestEvents {
    private QuestEvents() {}

    public enum What {
        /** {@code detail} is the first step's number. */
        TAKEN,
        /** {@code detail} is the step's number. */
        STEP,
        /** {@code detail} is the name of the ending. */
        COMPLETED,
        /** {@code detail} is {@code time}, {@code death}, {@code closed}, {@code told}, or the id of the quest_fail node. */
        FAILED,
        /** An operator took it out of the player's past; {@code detail} is empty. */
        FORGOTTEN
    }

    @FunctionalInterface
    public interface Listener {
        void on(ServerPlayer player, String quest, What what, String detail);
    }

    public static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    public static void fire(ServerPlayer player, String quest, What what, String detail) {
        for (Listener l : LISTENERS) l.on(player, quest, what, detail);
    }
}
