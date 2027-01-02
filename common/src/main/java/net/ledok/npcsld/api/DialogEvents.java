package net.ledok.npcsld.api;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Server-side hooks other mods can listen to. Loader-agnostic: plain listener lists, fired by the dialog
 * runtime. Register from your {@code npcs_ld} entrypoint.
 */
public final class DialogEvents {
    private DialogEvents() {}

    /** A conversation began: the player is now looking at the first line of {@code dialog}. */
    @FunctionalInterface
    public interface ConversationStarted {
        void onStarted(ServerPlayer player, @Nullable Entity npc, ResourceLocation dialog);
    }

    /** A conversation ended, however it ended (last line, close action, Esc, walking away, disconnect). */
    @FunctionalInterface
    public interface ConversationEnded {
        void onEnded(ServerPlayer player, @Nullable Entity npc, ResourceLocation dialog);
    }

    public static final List<ConversationStarted> STARTED = new CopyOnWriteArrayList<>();
    public static final List<ConversationEnded> ENDED = new CopyOnWriteArrayList<>();

    public static void fireStarted(ServerPlayer player, @Nullable Entity npc, ResourceLocation dialog) {
        for (ConversationStarted l : STARTED) told(() -> l.onStarted(player, npc, dialog));
    }

    public static void fireEnded(ServerPlayer player, @Nullable Entity npc, ResourceLocation dialog) {
        for (ConversationEnded l : ENDED) told(() -> l.onEnded(player, npc, dialog));
    }

    /** A listener that fails must not take the conversation with it, nor the listeners after it. */
    private static void told(Runnable listener) {
        try {
            listener.run();
        } catch (RuntimeException | LinkageError e) {
            net.ledok.npcsld.NpcsLd.LOGGER.error("A dialog event listener failed", e);
        }
    }
}
