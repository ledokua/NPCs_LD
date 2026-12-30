package net.ledok.npcsld.neoforge;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.NpcsLdCommands;
import net.ledok.npcsld.api.NpcsLdAddon;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.ledok.npcsld.dialog.runtime.DialogSessions;
import net.ledok.npcsld.dialog.runtime.EditorServer;
import net.ledok.npcsld.menu.ItemPickMenu;
import net.ledok.npcsld.neoforge.client.NeoForgeClientPayloads;
import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.npcsld.network.EditorPayloads;
import net.ledok.npcsld.network.QuestEditorPayloads;
import net.ledok.npcsld.quest.QuestHooks;
import net.ledok.npcsld.npc.NpcPresetManager;
import net.ledok.npcsld.platform.RegistryHelper;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.ServiceLoader;

@Mod(NpcsLd.MOD_ID)
public final class NpcsLdNeoForge {
    public NpcsLdNeoForge(IEventBus modBus) {
        NpcsLd.init();
        // Addons register their condition/action/node types as ServiceLoader providers of NpcsLdAddon.
        ServiceLoader.load(NpcsLdAddon.class).forEach(NpcsLdAddon::register);

        modBus.register(RegistryHelper.INSTANCE); // queued entity types, items, attributes, creative tabs
        modBus.addListener((RegisterEvent e) -> e.register(Registries.MENU, helper ->
                // MenuType's constructor is opened by NeoForge's access transformer (common is vanilla-only).
                ItemPickMenu.register(new MenuType<>(ItemPickMenu::new, FeatureFlags.DEFAULT_FLAGS))));
        modBus.addListener(NpcsLdNeoForge::registerPayloads);

        NeoForge.EVENT_BUS.addListener((AddReloadListenerEvent e) -> {
            e.addListener(DialogManager.get());
            e.addListener(NpcPresetManager.get());
            e.addListener(net.ledok.npcsld.dialog.ServerLang.get());
            e.addListener(net.ledok.npcsld.reputation.ReputationManager.get());
            e.addListener(net.ledok.npcsld.quest.QuestTemplates.get());
        });
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> NpcsLdCommands.register(e.getDispatcher(), e.getBuildContext()));

        // Local dialog folders + flags directory follow the server lifecycle.
        NeoForge.EVENT_BUS.addListener((ServerStartingEvent e) -> {
            PlayerFlagsData.ensureDataDir(e.getServer());
            DialogManager.get().setLocalPaths(FMLPaths.CONFIGDIR.get(), PlayerFlagsData.worldDataDir(e.getServer()));
            net.ledok.npcsld.dialog.ServerLang.get().setLocalDir(
                    FMLPaths.CONFIGDIR.get().resolve("npcs_ld").resolve("lang"));
            DialogManager.registries(e.getServer().registryAccess());
            QuestHooks.onServerStarting(e.getServer(), FMLPaths.CONFIGDIR.get());
        });
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
            DialogManager.get().reloadLocal();
            net.ledok.npcsld.dialog.ServerLang.get().reloadLocal();
            QuestHooks.onServerStarted(e.getServer());
        });
        // Item tags are bound after the datapack reload listeners ran; dialogs using {item:#tag} are checked then.
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.TagsUpdatedEvent e) -> {
            if (e.getUpdateCause() == net.neoforged.neoforge.event.TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
                DialogManager.get().onTagsLoaded();
            }
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> {
            DialogSessions.closeAll();
            DialogManager.get().setLocalPaths(null, null);
            net.ledok.npcsld.dialog.ServerLang.get().setLocalDir(null);
            DialogManager.registries(null);
            net.ledok.npcsld.dialog.runtime.DamageTally.clear();
        });
        // Common-level compat clears its in-memory counters through this.
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppedEvent e) -> {
            net.ledok.npcsld.api.ServerEvents.fireServerStopped();
            QuestHooks.onServerStopped();
        });
        // Last in line, so a death another mod calls off is none.
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, (net.neoforged.neoforge.event.entity.living.LivingDeathEvent e) ->
                net.ledok.npcsld.quest.QuestEngine.onDeath(e.getEntity(), e.getSource()));
        // Feeds the wait_for-only "dealt damage" condition, with the damage actually taken (after armor).
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post e) -> {
            if (e.getSource().getEntity() instanceof ServerPlayer attacker) {
                net.ledok.npcsld.dialog.runtime.DamageTally.record(attacker, e.getEntity(), e.getNewDamage());
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer player) {
                DialogSessions.onDisconnect(player);
                QuestHooks.onDisconnect(player);
            }
        });
        // Picks a conversation parked at the last disconnect (or server stop) back up.
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer player) {
                DialogSessions.onJoin(player);
                QuestHooks.onJoin(player);
            }
        });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> {
            DialogSessions.tick(e.getServer());
            net.ledok.npcsld.quest.QuestEngine.tick(e.getServer());
        });
    }

    /**
     * Both directions on both sides. Client-bound handlers only name {@link NeoForgeClientPayloads} inside
     * lambda bodies, which a dedicated server never runs, so the client classes behind it are never loaded there.
     */
    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar(NpcsLd.MOD_ID);
        r.playToClient(DialogPayloads.Update.TYPE, DialogPayloads.Update.STREAM_CODEC, (p, ctx) -> NeoForgeClientPayloads.update(p));
        r.playToClient(DialogPayloads.Close.TYPE, DialogPayloads.Close.STREAM_CODEC, (p, ctx) -> NeoForgeClientPayloads.close(p));
        r.playToClient(DialogPayloads.NpcBubble.TYPE, DialogPayloads.NpcBubble.STREAM_CODEC, (p, ctx) -> NeoForgeClientPayloads.bubble(p));
        r.playToClient(DialogPayloads.NpcMessage.TYPE, DialogPayloads.NpcMessage.STREAM_CODEC, (p, ctx) -> NeoForgeClientPayloads.message(p));
        r.playToClient(EditorPayloads.Open.TYPE, EditorPayloads.Open.STREAM_CODEC, (p, ctx) -> NeoForgeClientPayloads.open(p));
        r.playToClient(EditorPayloads.SaveResult.TYPE, EditorPayloads.SaveResult.STREAM_CODEC, (p, ctx) -> NeoForgeClientPayloads.saveResult(p));
        r.playToClient(EditorPayloads.DialogList.TYPE, EditorPayloads.DialogList.STREAM_CODEC, (p, ctx) -> NeoForgeClientPayloads.dialogList(p));
        r.playToClient(EditorPayloads.LangTable.TYPE, EditorPayloads.LangTable.STREAM_CODEC, (p, ctx) -> NeoForgeClientPayloads.langTable(p));

        r.playToServer(EditorPayloads.Save.TYPE, EditorPayloads.Save.STREAM_CODEC, (p, ctx) -> EditorServer.save(server(ctx.player()), p));
        r.playToServer(EditorPayloads.RequestOpen.TYPE, EditorPayloads.RequestOpen.STREAM_CODEC, (p, ctx) -> EditorServer.requestOpen(server(ctx.player()), p));
        r.playToServer(EditorPayloads.ExtractLang.TYPE, EditorPayloads.ExtractLang.STREAM_CODEC, (p, ctx) -> EditorServer.extractLang(server(ctx.player()), p));
        r.playToServer(EditorPayloads.RequestDialogList.TYPE, EditorPayloads.RequestDialogList.STREAM_CODEC, (p, ctx) -> EditorServer.sendDialogList(server(ctx.player())));
        r.playToServer(EditorPayloads.RequestLang.TYPE, EditorPayloads.RequestLang.STREAM_CODEC, (p, ctx) -> EditorServer.sendLang(server(ctx.player())));
        r.playToServer(EditorPayloads.UpdateNpc.TYPE, EditorPayloads.UpdateNpc.STREAM_CODEC, (p, ctx) -> EditorServer.updateNpc(server(ctx.player()), p));
        r.playToServer(EditorPayloads.SaveNpcPreset.TYPE, EditorPayloads.SaveNpcPreset.STREAM_CODEC, (p, ctx) -> EditorServer.saveNpcPreset(server(ctx.player()), p));
        r.playToServer(EditorPayloads.SetNpcSlot.TYPE, EditorPayloads.SetNpcSlot.STREAM_CODEC, (p, ctx) -> EditorServer.setNpcSlot(server(ctx.player()), p));
        r.playToServer(DialogPayloads.Choose.TYPE, DialogPayloads.Choose.STREAM_CODEC, (p, ctx) -> DialogSessions.handleChoose(server(ctx.player()), p));
        r.playToServer(DialogPayloads.CloseRequest.TYPE, DialogPayloads.CloseRequest.STREAM_CODEC, (p, ctx) -> DialogSessions.handleCloseRequest(server(ctx.player()), p));
        r.playToClient(DialogPayloads.CloseScreen.TYPE, DialogPayloads.CloseScreen.STREAM_CODEC, (p, ctx) -> NeoForgeClientPayloads.closeScreen(p));
        r.playToClient(DialogPayloads.WatchCondition.TYPE, DialogPayloads.WatchCondition.STREAM_CODEC, (p, ctx) -> NeoForgeClientPayloads.watchCondition(p));
        r.playToClient(DialogPayloads.WaitProgress.TYPE, DialogPayloads.WaitProgress.STREAM_CODEC, (p, ctx) -> NeoForgeClientPayloads.waitProgress(p));
        r.playToClient(net.ledok.npcsld.network.JournalPayloads.Entries.TYPE, net.ledok.npcsld.network.JournalPayloads.Entries.STREAM_CODEC,
                (p, ctx) -> NeoForgeClientPayloads.journal(p));
        r.playToClient(net.ledok.npcsld.network.JournalPayloads.Open.TYPE, net.ledok.npcsld.network.JournalPayloads.Open.STREAM_CODEC,
                (p, ctx) -> NeoForgeClientPayloads.openJournal(p));
        r.playToClient(net.ledok.npcsld.network.JournalPayloads.Notice.TYPE, net.ledok.npcsld.network.JournalPayloads.Notice.STREAM_CODEC,
                (p, ctx) -> NeoForgeClientPayloads.questNotice(p));
        r.playToClient(net.ledok.npcsld.network.ReputationPayloads.Standings.TYPE, net.ledok.npcsld.network.ReputationPayloads.Standings.STREAM_CODEC,
                (p, ctx) -> NeoForgeClientPayloads.standings(p));
        r.playToClient(QuestEditorPayloads.Answer.TYPE, QuestEditorPayloads.Answer.STREAM_CODEC, (p, ctx) -> NeoForgeClientPayloads.questEditor(p));
        r.playToServer(QuestEditorPayloads.Ask.TYPE, QuestEditorPayloads.Ask.STREAM_CODEC,
                (p, ctx) -> net.ledok.npcsld.dialog.runtime.QuestEditorServer.ask(server(ctx.player()), p));
        r.playToServer(DialogPayloads.WatchSatisfied.TYPE, DialogPayloads.WatchSatisfied.STREAM_CODEC, (p, ctx) -> DialogSessions.handleWatchSatisfied(server(ctx.player()), p));
    }

    private static ServerPlayer server(net.minecraft.world.entity.player.Player player) {
        return (ServerPlayer) player;
    }
}
