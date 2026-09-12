package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;

/** Grants (all criteria of) an advancement to the player, or revokes it. */
public record AdvancementAction(ResourceLocation advancement, boolean revoke) implements Action {
    public static final MapCodec<AdvancementAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.fieldOf("advancement").forGetter(AdvancementAction::advancement),
            Codec.BOOL.optionalFieldOf("revoke", false).forGetter(AdvancementAction::revoke)
    ).apply(i, AdvancementAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.ADVANCEMENT; }

    @Override
    public void execute(DialogContext ctx) {
        var player = ctx.player();
        AdvancementHolder holder = player.server.getAdvancements().get(advancement);
        if (holder == null) return;
        var progress = player.getAdvancements().getOrStartProgress(holder);
        if (revoke) {
            for (String c : progress.getCompletedCriteria()) player.getAdvancements().revoke(holder, c);
        } else {
            for (String c : progress.getRemainingCriteria()) player.getAdvancements().award(holder, c);
        }
    }
}
