package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.Codec;
import net.ledok.npcsld.dialog.DialogContext;

/** Something executed when flow passes through an action node. Register new kinds via {@link ActionTypes#register}. */
public interface Action {
    Codec<Action> CODEC = Codec.lazyInitialized(() -> ActionTypes.REGISTRY.codec());

    ActionType<?> type();

    void execute(DialogContext ctx);

    /**
     * Highest permission level this action needs to run, for editor validation and server allow-listing.
     * 0 means "none".
     */
    default int requiredPermissionLevel() { return 0; }
}
