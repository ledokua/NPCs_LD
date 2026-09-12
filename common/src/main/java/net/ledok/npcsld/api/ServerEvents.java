package net.ledok.npcsld.api;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Loader-agnostic server lifecycle hooks, fired by each loader module. Lets common-level compat react to
 * the server going away (clearing in-memory counters) without naming a loader's event API.
 */
public final class ServerEvents {
    private ServerEvents() {}

    /** Runs after the server has stopped (singleplayer: on leaving the world). */
    public static final List<Runnable> SERVER_STOPPED = new CopyOnWriteArrayList<>();

    public static void fireServerStopped() {
        SERVER_STOPPED.forEach(Runnable::run);
    }
}
