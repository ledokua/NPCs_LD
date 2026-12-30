package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.Codec;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Something executed when flow passes through an action node. Register new kinds via {@link ActionTypes#register}. */
public interface Action {
    Codec<Action> CODEC = Codec.lazyInitialized(() -> ActionTypes.REGISTRY.codec());

    ActionType<?> type();

    void execute(DialogContext ctx);

    /**
     * What a player gets by it, for the rewards a quest shows beforehand: items as cards, anything else as a line of
     * text. Says nothing by default, which is right for whatever is no gift.
     */
    default void describeReward(List<ItemStack> items, List<Component> notes) {}

    /**
     * Highest permission level this action needs to run, for editor validation and server allow-listing.
     * 0 means "none".
     */
    default int requiredPermissionLevel() { return 0; }
}
