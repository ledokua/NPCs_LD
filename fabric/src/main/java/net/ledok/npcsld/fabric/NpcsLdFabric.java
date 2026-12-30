package net.ledok.npcsld.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.ledok.npcsld.dialog.runtime.DialogSessions;
import net.ledok.npcsld.dialog.runtime.EditorServer;
import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.npcsld.network.EditorPayloads;
import net.ledok.npcsld.network.QuestEditorPayloads;
import net.ledok.npcsld.quest.QuestHooks;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.NpcsLdCommands;
import net.ledok.npcsld.dialog.DialogManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public final class NpcsLdFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        NpcsLd.init();
        // Addons register their condition/action/node types via the "npcs_ld" entrypoint.
        FabricLoader.getInstance().getEntrypoints("npcs_ld", net.ledok.npcsld.api.NpcsLdAddon.class)
                .forEach(net.ledok.npcsld.api.NpcsLdAddon::register);
        // MultiLoader mod compat is guarded inside NpcsLd.init(); only Fabric-only mods are guarded here,
        // with the same rule: the class is only loaded inside its guard.
        FabricLoader loader = FabricLoader.getInstance();
        if (loader.isModLoaded("economy_ld")) new net.ledok.npcsld.fabric.compat.economy.EconomyLdCompat().register();
        if (loader.isModLoaded("trinkets")) new net.ledok.npcsld.fabric.compat.trinkets.TrinketsCompat().register();
        // MenuType's constructor is opened by fabric-api's transitive access widener (common is vanilla-only).
        net.ledok.npcsld.menu.ItemPickMenu.register(
                new net.minecraft.world.inventory.MenuType<>(net.ledok.npcsld.menu.ItemPickMenu::new,
                        net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));

        FabricReload.register(PackType.SERVER_DATA, NpcsLd.id("dialogs"), DialogManager.get());
        FabricReload.register(PackType.SERVER_DATA, NpcsLd.id("npc_lang"), net.ledok.npcsld.dialog.ServerLang.get());
        FabricReload.register(PackType.SERVER_DATA, NpcsLd.id("npc_presets"), net.ledok.npcsld.npc.NpcPresetManager.get());
        FabricReload.register(PackType.SERVER_DATA, NpcsLd.id("npc_reputations"), net.ledok.npcsld.reputation.ReputationManager.get());
        FabricReload.register(PackType.SERVER_DATA, NpcsLd.id("quest_templates"), net.ledok.npcsld.quest.QuestTemplates.get());

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                NpcsLdCommands.register(dispatcher, registryAccess));

        // Payloads (both directions must be registered on both sides).
        PayloadTypeRegistry.playS2C().register(DialogPayloads.Update.TYPE, DialogPayloads.Update.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(DialogPayloads.Close.TYPE, DialogPayloads.Close.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(DialogPayloads.NpcBubble.TYPE, DialogPayloads.NpcBubble.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(DialogPayloads.NpcMessage.TYPE, DialogPayloads.NpcMessage.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(EditorPayloads.Open.TYPE, EditorPayloads.Open.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(EditorPayloads.SaveResult.TYPE, EditorPayloads.SaveResult.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(EditorPayloads.Save.TYPE, EditorPayloads.Save.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(EditorPayloads.Save.TYPE,
                (payload, context) -> EditorServer.save(context.player(), payload));
        PayloadTypeRegistry.playC2S().register(EditorPayloads.ExtractLang.TYPE, EditorPayloads.ExtractLang.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(EditorPayloads.ExtractLang.TYPE,
                (payload, context) -> EditorServer.extractLang(context.player(), payload));
        PayloadTypeRegistry.playC2S().register(EditorPayloads.RequestOpen.TYPE, EditorPayloads.RequestOpen.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(EditorPayloads.RequestOpen.TYPE,
                (payload, context) -> EditorServer.requestOpen(context.player(), payload));
        PayloadTypeRegistry.playC2S().register(EditorPayloads.RequestDialogList.TYPE, EditorPayloads.RequestDialogList.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(EditorPayloads.RequestDialogList.TYPE,
                (payload, context) -> EditorServer.sendDialogList(context.player()));
        PayloadTypeRegistry.playS2C().register(EditorPayloads.DialogList.TYPE, EditorPayloads.DialogList.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(EditorPayloads.RequestLang.TYPE, EditorPayloads.RequestLang.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(EditorPayloads.RequestLang.TYPE,
                (payload, context) -> EditorServer.sendLang(context.player()));
        PayloadTypeRegistry.playS2C().register(EditorPayloads.LangTable.TYPE, EditorPayloads.LangTable.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(EditorPayloads.UpdateNpc.TYPE, EditorPayloads.UpdateNpc.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(EditorPayloads.UpdateNpc.TYPE,
                (payload, context) -> EditorServer.updateNpc(context.player(), payload));
        PayloadTypeRegistry.playC2S().register(EditorPayloads.SaveNpcPreset.TYPE, EditorPayloads.SaveNpcPreset.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(EditorPayloads.SaveNpcPreset.TYPE,
                (payload, context) -> EditorServer.saveNpcPreset(context.player(), payload));
        PayloadTypeRegistry.playC2S().register(EditorPayloads.SetNpcSlot.TYPE, EditorPayloads.SetNpcSlot.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(EditorPayloads.SetNpcSlot.TYPE,
                (payload, context) -> EditorServer.setNpcSlot(context.player(), payload));
        PayloadTypeRegistry.playC2S().register(DialogPayloads.Choose.TYPE, DialogPayloads.Choose.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(DialogPayloads.CloseRequest.TYPE, DialogPayloads.CloseRequest.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(DialogPayloads.Choose.TYPE,
                (payload, context) -> DialogSessions.handleChoose(context.player(), payload));
        ServerPlayNetworking.registerGlobalReceiver(DialogPayloads.CloseRequest.TYPE,
                (payload, context) -> DialogSessions.handleCloseRequest(context.player(), payload));
        PayloadTypeRegistry.playS2C().register(DialogPayloads.CloseScreen.TYPE, DialogPayloads.CloseScreen.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(DialogPayloads.WatchCondition.TYPE, DialogPayloads.WatchCondition.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(DialogPayloads.WaitProgress.TYPE, DialogPayloads.WaitProgress.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(DialogPayloads.WatchSatisfied.TYPE, DialogPayloads.WatchSatisfied.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(DialogPayloads.WatchSatisfied.TYPE,
                (payload, context) -> DialogSessions.handleWatchSatisfied(context.player(), payload));

        PayloadTypeRegistry.playS2C().register(net.ledok.npcsld.network.JournalPayloads.Entries.TYPE,
                net.ledok.npcsld.network.JournalPayloads.Entries.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(net.ledok.npcsld.network.JournalPayloads.Open.TYPE,
                net.ledok.npcsld.network.JournalPayloads.Open.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(net.ledok.npcsld.network.JournalPayloads.Notice.TYPE,
                net.ledok.npcsld.network.JournalPayloads.Notice.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(net.ledok.npcsld.network.ReputationPayloads.Standings.TYPE,
                net.ledok.npcsld.network.ReputationPayloads.Standings.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(QuestEditorPayloads.Answer.TYPE, QuestEditorPayloads.Answer.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(QuestEditorPayloads.Ask.TYPE, QuestEditorPayloads.Ask.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(QuestEditorPayloads.Ask.TYPE,
                (payload, context) -> net.ledok.npcsld.dialog.runtime.QuestEditorServer.ask(context.player(), payload));

        // Local dialog folders + flags directory follow the server lifecycle.
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            PlayerFlagsData.ensureDataDir(server);
            DialogManager.get().setLocalPaths(FabricLoader.getInstance().getConfigDir(), PlayerFlagsData.worldDataDir(server));
            net.ledok.npcsld.dialog.ServerLang.get().setLocalDir(
                    FabricLoader.getInstance().getConfigDir().resolve("npcs_ld").resolve("lang"));
            DialogManager.registries(server.registryAccess());
            QuestHooks.onServerStarting(server, FabricLoader.getInstance().getConfigDir());
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            DialogManager.get().reloadLocal();
            net.ledok.npcsld.dialog.ServerLang.get().reloadLocal();
            QuestHooks.onServerStarted(server);
        });
        // Item tags are bound after the datapack reload listeners ran; dialogs using {item:#tag} are checked then.
        net.fabricmc.fabric.api.event.lifecycle.v1.CommonLifecycleEvents.TAGS_LOADED.register((registries, client) -> {
            if (!client) DialogManager.get().onTagsLoaded();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            DialogSessions.closeAll();
            DialogManager.get().setLocalPaths(null, null);
            net.ledok.npcsld.dialog.ServerLang.get().setLocalDir(null);
            DialogManager.registries(null);
            net.ledok.npcsld.dialog.runtime.DamageTally.clear();
        });
        // Common-level compat clears its in-memory counters through this (Fabric-only compat registers
        // its own SERVER_STOPPED handlers directly).
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            net.ledok.npcsld.api.ServerEvents.fireServerStopped();
            QuestHooks.onServerStopped();
        });
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register(net.ledok.npcsld.quest.QuestEngine::onDeath);
        // Feeds the wait_for-only "dealt damage" condition, with the damage actually taken (after armor).
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DAMAGE.register(
                (entity, source, baseDamage, damageTaken, blocked) -> {
                    if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer attacker) {
                        net.ledok.npcsld.dialog.runtime.DamageTally.record(attacker, entity, damageTaken);
                    }
                });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            DialogSessions.onDisconnect(handler.getPlayer());
            QuestHooks.onDisconnect(handler.getPlayer());
        });
        // Picks a conversation parked at the last disconnect (or server stop) back up.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            DialogSessions.onJoin(handler.getPlayer());
            QuestHooks.onJoin(handler.getPlayer());
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(DialogSessions::tick);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(net.ledok.npcsld.quest.QuestEngine::tick);
    }
}
