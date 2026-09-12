package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.DialogContext;
import com.mojang.serialization.DataResult;

import java.util.Locale;

/**
 * Runs a command as the NPC, the player or the server, with an explicit permission level that is visible on the
 * node. {@code @p}-style selectors resolve against the executor; {@code {player}} and friends are substituted first
 * (see {@link net.ledok.npcsld.util.Placeholders}).
 */
public record RunCommandAction(String command, DialogContext.RunAs runAs, int permissionLevel) implements Action {
    private static final Codec<DialogContext.RunAs> RUN_AS_CODEC = Codec.STRING.comapFlatMap(
            s -> {
                try {
                    return DataResult.success(DialogContext.RunAs.valueOf(s.toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException e) {
                    return DataResult.error(() -> "Unknown run_as: " + s + " (npc|player|server)");
                }
            },
            v -> v.name().toLowerCase(Locale.ROOT));

    public static final MapCodec<RunCommandAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("command").forGetter(RunCommandAction::command),
            RUN_AS_CODEC.optionalFieldOf("run_as", DialogContext.RunAs.NPC).forGetter(RunCommandAction::runAs),
            Codec.intRange(0, 4).optionalFieldOf("permission_level", 2).forGetter(RunCommandAction::permissionLevel)
    ).apply(i, RunCommandAction::new));

    @Override
    public ActionType<?> type() { return ActionTypes.RUN_COMMAND; }

    @Override
    public void execute(DialogContext ctx) {
        ctx.runCommand(command, runAs, permissionLevel);
    }

    @Override
    public int requiredPermissionLevel() { return permissionLevel; }
}
