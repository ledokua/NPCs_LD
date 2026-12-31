package net.ledok.npcsld;

import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.quest.PlayerQuests;
import net.ledok.npcsld.quest.QuestChecks;
import net.ledok.npcsld.quest.QuestEngine;
import net.ledok.npcsld.quest.QuestHooks;
import net.ledok.npcsld.quest.QuestIndex;
import net.ledok.npcsld.quest.QuestSettings;
import net.ledok.npcsld.quest.QuestTexts;
import net.ledok.npcsld.reputation.ReputationManager;
import net.ledok.npcsld.reputation.Reputations;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <pre>
 * /npcs_ld quests list | check | reload | info &lt;quest&gt; [player]
 * /npcs_ld quests take|fail|forget &lt;players&gt; &lt;quest&gt;
 * /npcs_ld quests step &lt;players&gt; &lt;quest&gt; &lt;step&gt;
 * /npcs_ld quests complete &lt;players&gt; &lt;quest&gt; [ending]
 * /npcs_ld quests event &lt;players&gt; &lt;event&gt; [times]
 * /npcs_ld quests settings [key] [value]
 * /npcs_ld quests editor
 * /npcs_ld reputation list [player] | reload
 * /npcs_ld reputation get &lt;player&gt; &lt;reputation&gt;
 * /npcs_ld reputation add|set &lt;players&gt; &lt;reputation&gt; &lt;points&gt;
 * /npcs_ld reputation clear &lt;players&gt; &lt;reputation&gt;
 * </pre>
 */
final class QuestCommands {
    private static final SuggestionProvider<CommandSourceStack> QUESTS = (ctx, b) ->
            SharedSuggestionProvider.suggest(QuestIndex.get().quests().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> REPUTATIONS = (ctx, b) ->
            SharedSuggestionProvider.suggestResource(ReputationManager.get().all().keySet(), b);
    private static final SimpleCommandExceptionType NO_QUEST = new SimpleCommandExceptionType(Component.translatable("npcs_ld.cmd.quests.unknown"));
    private static final SimpleCommandExceptionType NO_REPUTATION = new SimpleCommandExceptionType(Component.translatable("npcs_ld.cmd.reputation.unknown"));

    private static final com.mojang.brigadier.exceptions.DynamicCommandExceptionType BAD_SETTING =
            new com.mojang.brigadier.exceptions.DynamicCommandExceptionType(k -> Component.translatable("npcs_ld.cmd.quests.setting", k));

    private QuestCommands() {}

    /** What a command does to one player; false when it did not apply to them. */
    @FunctionalInterface
    private interface Deed { boolean to(ServerPlayer player) throws CommandSyntaxException; }

    private static RequiredArgumentBuilder<CommandSourceStack, EntitySelector> players() {
        return Commands.argument("players", EntityArgument.players());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> quest() {
        return Commands.argument("quest", StringArgumentType.word()).suggests(QUESTS);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, ResourceLocation> reputation() {
        return Commands.argument("reputation", ResourceLocationArgument.id()).suggests(REPUTATIONS);
    }

    private static QuestIndex.Quest quest(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        QuestIndex.Quest q = QuestIndex.get().quest(StringArgumentType.getString(ctx, "quest"));
        if (q == null) throw NO_QUEST.create();
        return q;
    }

    private static ResourceLocation reputation(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ResourceLocation id = ResourceLocationArgument.getId(ctx, "reputation");
        if (ReputationManager.get().reputation(id) == null) throw NO_REPUTATION.create();
        return id;
    }

    private static int each(CommandContext<CommandSourceStack> ctx, Deed deed) throws CommandSyntaxException {
        Collection<ServerPlayer> all = EntityArgument.getPlayers(ctx, "players");
        int done = 0;
        for (ServerPlayer p : all) if (deed.to(p)) done++;
        int n = done;
        if (n == 0) ctx.getSource().sendFailure(Component.translatable("npcs_ld.cmd.quests.nobody"));
        else ctx.getSource().sendSuccess(() -> Component.translatable("npcs_ld.cmd.quests.done", n, all.size()), true);
        return n;
    }

    static LiteralArgumentBuilder<CommandSourceStack> quests() {
        return Commands.literal("quests")
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("check").executes(ctx -> check(ctx.getSource())))
                .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())))
                .then(Commands.literal("info").then(quest()
                        .executes(ctx -> info(ctx.getSource(), quest(ctx), ctx.getSource().getPlayer()))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> info(ctx.getSource(), quest(ctx), EntityArgument.getPlayer(ctx, "player"))))))
                .then(Commands.literal("take").then(players().then(quest().executes(ctx -> {
                    QuestIndex.Quest q = quest(ctx);
                    // An operator's word stands over 'after' and 'requires', but nobody gets a quest twice at once.
                    return each(ctx, p -> {
                        if (QuestEngine.active(p, q.id()) || q.start() == null) return false;
                        QuestEngine.begin(p, q, null);
                        return true;
                    });
                }))))
                .then(Commands.literal("step").then(players().then(quest()
                        .then(Commands.argument("step", IntegerArgumentType.integer(1)).suggests((ctx, b) -> {
                            QuestIndex.Quest q = QuestIndex.get().quest(StringArgumentType.getString(ctx, "quest"));
                            return SharedSuggestionProvider.suggest(q == null ? List.of() : q.steps().keySet().stream().map(String::valueOf).toList(), b);
                        }).executes(ctx -> {
                            QuestIndex.Quest q = quest(ctx);
                            return each(ctx, p -> QuestEngine.setStep(p, q, IntegerArgumentType.getInteger(ctx, "step")));
                        })))))
                .then(Commands.literal("complete").then(players().then(quest()
                        .executes(ctx -> complete(ctx, null))
                        .then(Commands.argument("ending", StringArgumentType.word()).suggests((ctx, b) -> {
                            QuestIndex.Quest q = QuestIndex.get().quest(StringArgumentType.getString(ctx, "quest"));
                            return SharedSuggestionProvider.suggest(q == null ? List.of() : q.ends().stream().map(e -> e.node().outcome()).toList(), b);
                        }).executes(ctx -> complete(ctx, StringArgumentType.getString(ctx, "ending")))))))
                .then(Commands.literal("fail").then(players().then(quest().executes(ctx -> {
                    String q = quest(ctx).id();
                    return each(ctx, p -> QuestEngine.fail(p, q));
                }))))
                // By name alone: a quest that was removed must still be forgettable.
                .then(Commands.literal("forget").then(players().then(quest().executes(ctx -> each(ctx, p -> {
                    QuestEngine.forget(p, StringArgumentType.getString(ctx, "quest"));
                    return true;
                })))))
                .then(Commands.literal("event").then(players().then(Commands.argument("event", StringArgumentType.word())
                        .executes(ctx -> event(ctx, 1))
                        .then(Commands.argument("times", IntegerArgumentType.integer(1))
                                .executes(ctx -> event(ctx, IntegerArgumentType.getInteger(ctx, "times")))))))
                .then(Commands.literal("settings")
                        .executes(ctx -> settings(ctx.getSource()))
                        .then(Commands.argument("key", StringArgumentType.word())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(settings().keySet(), b))
                                .executes(ctx -> setting(ctx, null))
                                .then(Commands.argument("value", StringArgumentType.word())
                                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(choices(StringArgumentType.getString(ctx, "key")), b))
                                        .executes(ctx -> setting(ctx, StringArgumentType.getString(ctx, "value"))))))
                .then(Commands.literal("editor").requires(CommandSourceStack::isPlayer).executes(ctx -> {
                    net.ledok.npcsld.dialog.runtime.QuestEditorServer.open(ctx.getSource().getPlayerOrException());
                    return 1;
                }));
    }

    // ---------------------------------------------------------------- the server's settings, by the names they have in the file

    /** {@code consequences} only stands in the file when it overrules the quests. */
    private static final String AS_QUESTS_SAY = "by_quest";

    /** Every setting by its key, groups flattened as {@code group.key}. */
    private static Map<String, String> settings() {
        Map<String, String> out = new LinkedHashMap<>();
        QuestSettings.full(QuestSettings.get()).getAsJsonObject().entrySet().forEach(e -> {
            if (!e.getValue().isJsonObject()) out.put(e.getKey(), e.getValue().getAsString());
            else e.getValue().getAsJsonObject().entrySet().forEach(x -> out.put(e.getKey() + "." + x.getKey(), x.getValue().getAsString()));
        });
        out.putIfAbsent("shown.consequences", AS_QUESTS_SAY);
        return out;
    }

    private static List<String> choices(String key) {
        if (key.equals("shown.consequences")) return List.of(AS_QUESTS_SAY, "none", "direction", "numbers");
        if (key.equals("shown.map")) return List.of("off", "known", "next", "all");
        if (key.equals("share_kills")) return List.of("0", "16", "32");
        return List.of("true", "false");
    }

    private static int settings(CommandSourceStack src) {
        settings().forEach((k, v) -> line(src, Component.literal(k + " = ").append(Component.literal(v).withStyle(ChatFormatting.AQUA))));
        return 1;
    }

    private static int setting(CommandContext<CommandSourceStack> ctx, String value) throws CommandSyntaxException {
        String key = StringArgumentType.getString(ctx, "key"), now = settings().get(key);
        if (now == null) throw BAD_SETTING.create(key);
        if (value != null && !value.equals(now)) {
            JsonObject all = QuestSettings.full(QuestSettings.get()).getAsJsonObject();
            int dot = key.indexOf('.');
            JsonObject in = dot < 0 ? all : all.getAsJsonObject(key.substring(0, dot));
            String name = key.substring(dot + 1);
            if (value.equals(AS_QUESTS_SAY)) in.remove(name);
            else if (value.equals("true") || value.equals("false")) in.addProperty(name, Boolean.parseBoolean(value));
            else if (value.matches("\\d{1,6}")) in.addProperty(name, Integer.parseInt(value));
            else in.addProperty(name, value);
            QuestSettings next = QuestSettings.CODEC.parse(JsonOps.INSTANCE, all).result().orElseThrow(() -> BAD_SETTING.create(key + " = " + value));
            try {
                QuestHooks.settingsChanged(ctx.getSource().getServer(), next);
            } catch (IOException e) {
                NpcsLd.LOGGER.error("Could not write the quest settings", e);
                throw BAD_SETTING.create(key);
            }
            now = settings().get(key);
        }
        String shown = now;
        ctx.getSource().sendSuccess(() -> Component.literal(key + " = ").append(Component.literal(shown).withStyle(ChatFormatting.AQUA)), value != null);
        return 1;
    }

    static LiteralArgumentBuilder<CommandSourceStack> reputations() {
        return Commands.literal("reputation")
                .then(Commands.literal("list")
                        .executes(ctx -> standings(ctx.getSource(), ctx.getSource().getPlayer()))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> standings(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
                .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())))
                .then(Commands.literal("get").then(Commands.argument("player", EntityArgument.player()).then(reputation().executes(ctx -> {
                    ServerPlayer p = EntityArgument.getPlayer(ctx, "player");
                    ResourceLocation id = reputation(ctx);
                    ctx.getSource().sendSuccess(() -> standing(p, id), false);
                    return Reputations.points(p, id);
                }))))
                .then(Commands.literal("add").then(players().then(reputation().then(Commands.argument("points", IntegerArgumentType.integer()).executes(ctx -> {
                    ResourceLocation id = reputation(ctx);
                    return each(ctx, p -> {
                        Reputations.add(p, id, IntegerArgumentType.getInteger(ctx, "points"), true);
                        return true;
                    });
                })))))
                .then(Commands.literal("set").then(players().then(reputation().then(Commands.argument("points", IntegerArgumentType.integer()).executes(ctx -> {
                    ResourceLocation id = reputation(ctx);
                    return each(ctx, p -> {
                        Reputations.set(p, id, IntegerArgumentType.getInteger(ctx, "points"));
                        return true;
                    });
                })))))
                .then(Commands.literal("clear").then(players().then(reputation().executes(ctx -> each(ctx, p -> {
                    Reputations.clear(p, ResourceLocationArgument.getId(ctx, "reputation"));
                    return true;
                })))));
    }

    private static void line(CommandSourceStack src, Component text) { src.sendSuccess(() -> text, false); }

    private static int list(CommandSourceStack src) {
        var all = QuestIndex.get().quests();
        line(src, Component.translatable("npcs_ld.cmd.quests.count", all.size()));
        all.values().forEach(q -> line(src, Component.translatable("npcs_ld.cmd.quests.row", q.id(), q.label(), q.steps().size(), q.ends().size())));
        return all.size();
    }

    private static int check(CommandSourceStack src) {
        List<String> problems = QuestChecks.all(src.getServer());
        if (problems.isEmpty()) line(src, Component.translatable("npcs_ld.cmd.quests.fine", QuestIndex.get().quests().size()).withStyle(ChatFormatting.GREEN));
        problems.forEach(p -> line(src, Component.literal(p).withStyle(ChatFormatting.YELLOW)));
        return problems.isEmpty() ? 1 : 0;
    }

    static int reload(CommandSourceStack src) {
        QuestHooks.reloadLocal();
        src.sendSuccess(() -> Component.translatable("npcs_ld.cmd.quests.reloaded", ReputationManager.get().all().size()), true);
        return 1;
    }

    private static int event(CommandContext<CommandSourceStack> ctx, int times) throws CommandSyntaxException {
        return each(ctx, p -> {
            QuestEngine.event(p, StringArgumentType.getString(ctx, "event"), times);
            return true;
        });
    }

    /** Without an ending, the first one. */
    private static int complete(CommandContext<CommandSourceStack> ctx, String ending) throws CommandSyntaxException {
        QuestIndex.Quest q = quest(ctx);
        QuestIndex.End end = ending == null ? q.ends().stream().findFirst().orElse(null) : q.ending(ending);
        return each(ctx, p -> {
            if (end == null) return false;
            QuestEngine.complete(p, q, end.node());
            return true;
        });
    }

    private static int info(CommandSourceStack src, QuestIndex.Quest q, ServerPlayer player) {
        line(src, Component.literal(q.id() + " — " + q.label()).withStyle(ChatFormatting.GOLD));
        q.steps().values().forEach(s -> {
            line(src, Component.translatable("npcs_ld.cmd.quests.step", s.number(), s.ref().toString()));
            s.stage().objectives().forEach(o -> line(src, Component.literal("    • ").append(QuestTexts.of(o))));
        });
        q.ends().forEach(e -> line(src, Component.translatable("npcs_ld.cmd.quests.ending", e.node().outcome(), e.from(), e.ref().toString())));
        if (player == null) return 1;
        PlayerQuests.Progress p = QuestEngine.progress(player, q.id());
        String state = QuestEngine.active(player, q.id()) ? (QuestEngine.ready(player, q) ? "ready" : "active") + ", step " + QuestEngine.step(player, q.id())
                : QuestEngine.completed(player, q.id()) ? "completed" + QuestEngine.outcome(player, q.id()).map(o -> " (" + o + ")").orElse("")
                : QuestEngine.failed(player, q.id()) ? "failed" : QuestEngine.available(player, q) ? "available" : "locked";
        line(src, Component.literal(player.getGameProfile().getName() + ": " + state
                + (p == null || !p.active() ? "" : " " + p.progress())).withStyle(ChatFormatting.AQUA));
        return 1;
    }

    private static int standings(CommandSourceStack src, ServerPlayer player) {
        var all = ReputationManager.get().all();
        line(src, Component.translatable("npcs_ld.cmd.reputation.count", all.size()));
        all.forEach((id, r) -> {
            if (player != null) line(src, standing(player, id));
            else line(src, Component.literal("  " + id + " — ").append(r.title()));
        });
        return all.size();
    }

    private static Component standing(ServerPlayer player, ResourceLocation id) {
        Component level = Reputations.level(player, id).map(l -> (Component) l.title().copy().withColor(l.color())).orElse(Component.empty());
        return Component.translatable("npcs_ld.cmd.reputation.row", player.getGameProfile().getName(), id.toString(), Reputations.points(player, id), level);
    }
}
