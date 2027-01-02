package net.ledok.npcsld;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.npc.ModelType;
import net.ledok.npcsld.npc.NpcData;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.npcsld.npc.NpcPreset;
import net.ledok.npcsld.npc.NpcPresets;
import net.ledok.npcsld.npc.NpcsLdEntities;
import net.ledok.npcsld.npc.SkinSource;
import net.ledok.vectorlib.text.MarkdownText;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * <pre>
 * /npcs_ld npc spawn [name] | spawn preset &lt;preset&gt;
 * /npcs_ld npc set &lt;npc&gt; name|skin|model|dialog|style|invulnerable|scale|namevisible ...
 * /npcs_ld npc export &lt;npc&gt; &lt;preset&gt; [world]
 * /npcs_ld npc presets
 * /npcs_ld npc remove &lt;npc&gt;
 * </pre>
 */
final class NpcCommands {
    private static final SimpleCommandExceptionType NOT_NPC = new SimpleCommandExceptionType(Component.translatable("npcs_ld.cmd.npc.not_npc"));
    private static final SuggestionProvider<CommandSourceStack> PRESETS = (ctx, b) ->
            SharedSuggestionProvider.suggest(NpcPresets.names(ctx.getSource().getServer()), b);
    private static final SuggestionProvider<CommandSourceStack> DIALOGS = (ctx, b) ->
            SharedSuggestionProvider.suggestResource(DialogManager.get().graphs().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> DEFAULT_SKINS = (ctx, b) ->
            SharedSuggestionProvider.suggest(java.util.List.of("steve", "alex", "ari", "efe", "kai", "makena", "noor", "sunny", "zuri"), b);

    private static final com.mojang.brigadier.exceptions.DynamicCommandExceptionType BAD_CONDITIONS =
            new com.mojang.brigadier.exceptions.DynamicCommandExceptionType(e -> Component.translatable("npcs_ld.cmd.npc.bad_conditions", e));

    private NpcCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("npc")
                .then(Commands.literal("spawn")
                        .executes(ctx -> spawn(ctx.getSource(), NpcData.DEFAULT))
                        .then(Commands.literal("preset")
                                .then(Commands.argument("preset", ResourceLocationArgument.id()).suggests(PRESETS)
                                        .executes(ctx -> spawnPreset(ctx.getSource(), NpcPresets.commandName(ResourceLocationArgument.getId(ctx, "preset"))))))
                        .then(Commands.argument("name", StringArgumentType.greedyString())
                                .executes(ctx -> spawn(ctx.getSource(), NpcData.DEFAULT.withName(
                                        MarkdownText.parse(StringArgumentType.getString(ctx, "name")))))))
                .then(Commands.literal("set").then(Commands.argument("npc", EntityArgument.entity())
                        .then(set("name", Commands.argument("value", StringArgumentType.greedyString()),
                                ctx -> d -> d.withName(MarkdownText.parse(StringArgumentType.getString(ctx, "value")))))
                        .then(Commands.literal("skin")
                                .then(set("default", Commands.argument("value", StringArgumentType.greedyString()).suggests(DEFAULT_SKINS),
                                        ctx -> d -> d.withSkin(new SkinSource.Default(StringArgumentType.getString(ctx, "value")))))
                                .then(set("player", Commands.argument("value", StringArgumentType.word()),
                                        ctx -> d -> d.withSkin(new SkinSource.Player(StringArgumentType.getString(ctx, "value")))))
                                .then(set("url", Commands.argument("value", StringArgumentType.greedyString()),
                                        ctx -> d -> d.withSkin(new SkinSource.Url(StringArgumentType.getString(ctx, "value"))))))
                        .then(Commands.literal("model")
                                .then(Commands.literal("auto").executes(ctx -> apply(ctx, d -> d.withModel(ModelType.AUTO))))
                                .then(Commands.literal("classic").executes(ctx -> apply(ctx, d -> d.withModel(ModelType.CLASSIC))))
                                .then(Commands.literal("slim").executes(ctx -> apply(ctx, d -> d.withModel(ModelType.SLIM)))))
                        .then(Commands.literal("dialog")
                                .then(Commands.literal("none").executes(ctx -> apply(ctx, d -> d.withDialog(Optional.empty()))))
                                .then(Commands.argument("value", ResourceLocationArgument.id()).suggests(DIALOGS)
                                        .executes(ctx -> apply(ctx, d -> d.withDialog(Optional.of(ResourceLocationArgument.getId(ctx, "value")))))))
                        .then(Commands.literal("style")
                                .then(Commands.literal("none").executes(ctx -> apply(ctx, d -> d.withStyle(Optional.empty()))))
                                .then(Commands.argument("value", ResourceLocationArgument.id())
                                        .executes(ctx -> apply(ctx, d -> d.withStyle(Optional.of(ResourceLocationArgument.getId(ctx, "value")))))))
                        .then(Commands.literal("reputation")
                                .then(Commands.literal("none").executes(ctx -> apply(ctx, d -> d.withReputation(Optional.empty()))))
                                .then(Commands.argument("value", ResourceLocationArgument.id()).suggests((ctx, b) -> SharedSuggestionProvider.suggestResource(
                                                net.ledok.npcsld.reputation.ReputationManager.get().all().keySet(), b))
                                        .executes(ctx -> apply(ctx, d -> d.withReputation(Optional.of(ResourceLocationArgument.getId(ctx, "value")))))))
                        .then(Commands.literal("visible_when")
                                .then(Commands.literal("always").executes(ctx -> apply(ctx, d -> d.withVisibleWhen(java.util.List.of()))))
                                .then(Commands.argument("conditions", StringArgumentType.greedyString()).executes(ctx -> {
                                    var when = conditions(StringArgumentType.getString(ctx, "conditions"));
                                    return apply(ctx, d -> d.withVisibleWhen(when));
                                })))
                        .then(set("invulnerable", Commands.argument("value", BoolArgumentType.bool()),
                                ctx -> d -> d.withInvulnerable(BoolArgumentType.getBool(ctx, "value"))))
                        .then(set("namevisible", Commands.argument("value", BoolArgumentType.bool()),
                                ctx -> d -> d.withNameVisible(BoolArgumentType.getBool(ctx, "value"))))
                        .then(set("scale", Commands.argument("value", FloatArgumentType.floatArg(0.1f, 10f)),
                                ctx -> d -> d.withScale(FloatArgumentType.getFloat(ctx, "value"))))))
                .then(Commands.literal("export").then(Commands.argument("npc", EntityArgument.entity())
                        .then(Commands.argument("preset", ResourceLocationArgument.id())
                                .executes(ctx -> export(ctx, false))
                                .then(Commands.literal("world").executes(ctx -> export(ctx, true))))))
                .then(Commands.literal("find")
                        .executes(ctx -> find(ctx, ""))
                        .then(Commands.argument("text", StringArgumentType.greedyString())
                                .executes(ctx -> find(ctx, StringArgumentType.getString(ctx, "text")))))
                .then(Commands.literal("presets").executes(ctx -> {
                    var all = NpcPresets.names(ctx.getSource().getServer());
                    ctx.getSource().sendSuccess(() -> Component.literal(all.size() + " preset(s): " + String.join(", ", all)), false);
                    return all.size();
                }))
                .then(Commands.literal("remove").then(Commands.argument("npc", EntityArgument.entity()).executes(ctx -> {
                    NpcEntity npc = npc(ctx);
                    npc.discard();
                    ctx.getSource().sendSuccess(() -> Component.translatable("npcs_ld.cmd.npc.removed", npc.getName()), true);
                    return 1;
                })));
    }

    /** {@code set <field> <value>} leaf. */
    private static <A extends ArgumentBuilder<CommandSourceStack, A>> LiteralArgumentBuilder<CommandSourceStack> set(
            String name, A valueArg, java.util.function.Function<CommandContext<CommandSourceStack>, UnaryOperator<NpcData>> change) {
        return Commands.literal(name).then(valueArg.executes(ctx -> apply(ctx, change.apply(ctx))));
    }

    /** One condition or a list of them, as they stand in dialog files. */
    private static java.util.List<net.ledok.npcsld.dialog.condition.Condition> conditions(String json) throws CommandSyntaxException {
        try {
            var parsed = com.google.gson.JsonParser.parseString(json);
            if (parsed.isJsonObject()) {
                var list = new com.google.gson.JsonArray();
                list.add(parsed);
                parsed = list;
            }
            return net.ledok.npcsld.dialog.condition.Condition.CODEC.listOf().parse(net.ledok.npcsld.dialog.DialogManager.ops(), parsed)
                    .getOrThrow(BAD_CONDITIONS::create);
        } catch (com.google.gson.JsonParseException e) {
            throw BAD_CONDITIONS.create(e.getMessage());
        }
    }

    /** Where NPCs stand, loaded or not; {@code text} is looked for in their names, dialogs and reputations. */
    private static int find(CommandContext<CommandSourceStack> ctx, String text) {
        String wanted = text.toLowerCase(java.util.Locale.ROOT);
        var found = net.ledok.npcsld.quest.Placements.get(ctx.getSource().getServer()).all().entrySet().stream().filter(e -> {
            var p = e.getValue();
            return (p.name().getString() + " " + p.dialog().map(Object::toString).orElse("") + " " + p.reputation().map(Object::toString).orElse(""))
                    .toLowerCase(java.util.Locale.ROOT).contains(wanted);
        }).toList();
        ctx.getSource().sendSuccess(() -> Component.translatable("npcs_ld.cmd.npc.found", found.size()), false);
        found.forEach(e -> {
            var at = e.getValue().at();
            String pos = at.pos().getX() + " " + at.pos().getY() + " " + at.pos().getZ();
            ctx.getSource().sendSuccess(() -> Component.literal("  ").append(e.getValue().name())
                    .append(Component.literal("  " + pos + "  " + at.dimension().location() + "  " + e.getValue().dialog().map(Object::toString).orElse("-"))
                            .withStyle(s -> s.withColor(net.minecraft.ChatFormatting.GRAY).withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                    net.minecraft.network.chat.ClickEvent.Action.SUGGEST_COMMAND, "/execute in " + at.dimension().location() + " run tp @s " + pos)))), false);
        });
        return found.size();
    }

    private static NpcEntity npc(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Entity e = EntityArgument.getEntity(ctx, "npc");
        if (e instanceof NpcEntity npc) return npc;
        throw NOT_NPC.create();
    }

    private static int apply(CommandContext<CommandSourceStack> ctx, UnaryOperator<NpcData> change) throws CommandSyntaxException {
        NpcEntity npc = npc(ctx);
        npc.update(change);
        ctx.getSource().sendSuccess(() -> Component.translatable("npcs_ld.cmd.npc.updated", npc.getName()), true);
        return 1;
    }

    private static int spawn(CommandSourceStack src, NpcData data) throws CommandSyntaxException {
        ServerPlayer player = src.getPlayerOrException();
        NpcEntity npc = NpcsLdEntities.npc().create(player.serverLevel());
        if (npc == null) return 0;
        Vec3 pos = player.position().add(player.getLookAngle().multiply(2, 0, 2));
        npc.moveTo(pos.x, player.getY(), pos.z, player.getYRot() + 180f, 0);
        npc.setYBodyRot(player.getYRot() + 180f);
        npc.setYHeadRot(player.getYRot() + 180f);
        npc.setData(data);
        npc.finalizeSpawn(player.serverLevel(), player.serverLevel().getCurrentDifficultyAt(npc.blockPosition()), MobSpawnType.COMMAND, null);
        player.serverLevel().addFreshEntity(npc);
        src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.npc.spawned", npc.getName()), true);
        return 1;
    }

    private static int spawnPreset(CommandSourceStack src, String name) throws CommandSyntaxException {
        Optional<NpcPreset> preset = NpcPresets.find(src.getServer(), name);
        if (preset.isEmpty()) {
            src.sendFailure(Component.translatable("npcs_ld.cmd.npc.bad_preset", name));
            return 0;
        }
        try {
            return spawn(src, NpcPresets.resolveForSpawn(name, preset.get(), id ->
                    src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.npc.preset_replaced", id.toString()).withStyle(net.minecraft.ChatFormatting.YELLOW), true)));
        } catch (IOException e) {
            src.sendFailure(Component.translatable("npcs_ld.cmd.npc.preset_write_failed", e.getMessage()));
            return 0;
        }
    }

    private static int export(CommandContext<CommandSourceStack> ctx, boolean world) throws CommandSyntaxException {
        NpcEntity npc = npc(ctx);
        String name = NpcPresets.commandName(ResourceLocationArgument.getId(ctx, "preset"));
        Path dir = world ? NpcPresets.worldDir(ctx.getSource().getServer()) : NpcPresets.configDir();
        try {
            Path file = NpcPresets.save(dir, name, NpcPresets.export(npc));
            ctx.getSource().sendSuccess(() -> Component.translatable("npcs_ld.cmd.npc.exported", file.toString()), true);
            return 1;
        } catch (IOException e) {
            ctx.getSource().sendFailure(Component.translatable("npcs_ld.cmd.npc.export_failed", e.getMessage()));
            return 0;
        }
    }
}
