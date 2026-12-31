package net.ledok.npcsld.dialog;

import net.ledok.npcsld.reputation.Reputations;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * What conditions and actions can see and do. Implemented by the server-side dialog session (M2.3);
 * the data model only depends on this interface.
 */
public interface DialogContext {
    ServerPlayer player();

    /** The NPC the player is talking to; may be null when evaluating outside a conversation (e.g. validation). */
    @Nullable Entity npc();

    DialogFlags flags();

    /** The reputation meant where none is named: that of the NPC. */
    default Optional<ResourceLocation> reputation() { return Reputations.own(npc()); }

    /** Whose permissions a command runs with. */
    /** Who executes a command: the NPC entity, the player, or the server console (full position-less source). */
    enum RunAs { NPC, PLAYER, SERVER }

    /**
     * Execute a command. Implementations enforce the server allowlist and the requested permission level and
     * report failures to the NPC owner, not just the log.
     */
    void runCommand(String command, RunAs runAs, int permissionLevel);

    void closeDialog();

    void openDialog(ResourceLocation dialogId);
}
