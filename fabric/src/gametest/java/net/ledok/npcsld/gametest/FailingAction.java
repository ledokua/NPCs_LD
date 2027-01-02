package net.ledok.npcsld.gametest;

import com.mojang.serialization.MapCodec;
import net.fabricmc.api.ModInitializer;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.action.ActionType;
import net.ledok.npcsld.dialog.action.ActionTypes;
import net.minecraft.resources.ResourceLocation;

/** {@code npcs_ld_gametest:fail}: an action of another mod whose API has changed. */
public record FailingAction() implements Action, ModInitializer {
    private static final ActionType<FailingAction> TYPE = new ActionType<>(MapCodec.unit(new FailingAction()));

    @Override public void onInitialize() {
        ActionTypes.REGISTRY.register(ResourceLocation.fromNamespaceAndPath("npcs_ld_gametest", "fail"), TYPE);
    }

    @Override public ActionType<?> type() { return TYPE; }

    @Override public void execute(DialogContext ctx) { throw new NoSuchMethodError("on purpose, for a test"); }
}
