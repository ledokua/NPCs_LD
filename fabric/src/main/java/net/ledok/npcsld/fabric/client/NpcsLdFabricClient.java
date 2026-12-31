package net.ledok.npcsld.fabric.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.client.ClientDialogState;
import net.ledok.npcsld.client.NpcsLdClient;
import net.ledok.npcsld.client.dialog.DialogStyles;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.ledok.npcsld.client.npc.NpcRenderer;
import net.ledok.npcsld.npc.NpcsLdEntities;
import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.npcsld.network.EditorPayloads;
import net.ledok.npcsld.client.editor.GraphEditorScreen;

public final class NpcsLdFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        NpcsLdClient.init();
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(c -> NpcsLdClient.clientTick());
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, w, h) ->
                net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents.allowMouseClick(screen).register(
                        (s, mouseX, mouseY, button) -> !NpcsLdClient.screenClick(button)));
        // Addons register editor forms (and palette entries) via the "npcs_ld_client" entrypoint.
        net.fabricmc.loader.api.FabricLoader.getInstance()
                .getEntrypoints("npcs_ld_client", net.ledok.npcsld.api.NpcsLdClientAddon.class)
                .forEach(net.ledok.npcsld.api.NpcsLdClientAddon::registerClient);
        // MultiLoader mod compat forms are guarded inside NpcsLdClient.init(); Fabric-only mods go here.
        var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
        if (loader.isModLoaded("economy_ld")) new net.ledok.npcsld.fabric.compat.economy.EconomyLdClient().registerClient();
        if (loader.isModLoaded("trinkets")) new net.ledok.npcsld.fabric.compat.trinkets.TrinketsClient().registerClient();
        net.ledok.npcsld.client.NpcsLdKeys.ALL.forEach(net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper::registerKeyBinding);
        net.ledok.npcsld.fabric.FabricReload.register(PackType.CLIENT_RESOURCES, NpcsLd.id("dialog_styles"), DialogStyles.get());
        net.ledok.npcsld.fabric.FabricReload.register(PackType.CLIENT_RESOURCES, NpcsLd.id("inline_textures"),
                net.ledok.npcsld.client.dialog.InlineTextures.RELOAD);
        EntityRendererRegistry.register(NpcsLdEntities.npc(), NpcRenderer::new);
        ClientPlayNetworking.registerGlobalReceiver(DialogPayloads.Update.TYPE,
                (payload, context) -> ClientDialogState.handleUpdate(payload));
        ClientPlayNetworking.registerGlobalReceiver(EditorPayloads.Open.TYPE,
                (payload, context) -> GraphEditorScreen.open(payload));
        ClientPlayNetworking.registerGlobalReceiver(EditorPayloads.SaveResult.TYPE,
                (payload, context) -> GraphEditorScreen.onSaveResult(payload));
        ClientPlayNetworking.registerGlobalReceiver(EditorPayloads.DialogList.TYPE,
                (payload, context) -> GraphEditorScreen.onDialogList(payload));
        ClientPlayNetworking.registerGlobalReceiver(EditorPayloads.LangTable.TYPE,
                (payload, context) -> net.ledok.npcsld.client.editor.LangKeys.onTable(payload));
        ClientPlayNetworking.registerGlobalReceiver(DialogPayloads.Close.TYPE,
                (payload, context) -> ClientDialogState.handleClose(payload));
        ClientPlayNetworking.registerGlobalReceiver(DialogPayloads.NpcBubble.TYPE,
                (payload, context) -> net.ledok.npcsld.client.npc.NpcBubbles.show(payload));
        ClientPlayNetworking.registerGlobalReceiver(DialogPayloads.NpcMessage.TYPE,
                (payload, context) -> net.ledok.npcsld.client.dialog.ClientMessages.show(payload));
        ClientPlayNetworking.registerGlobalReceiver(DialogPayloads.CloseScreen.TYPE,
                (payload, context) -> ClientDialogState.handleCloseScreen());
        ClientPlayNetworking.registerGlobalReceiver(DialogPayloads.WatchCondition.TYPE,
                (payload, context) -> net.ledok.npcsld.client.watch.ClientWatches.handle(payload));
        ClientPlayNetworking.registerGlobalReceiver(DialogPayloads.WaitProgress.TYPE,
                (payload, context) -> ClientDialogState.handleWaitProgress(payload));
        ClientPlayNetworking.registerGlobalReceiver(net.ledok.npcsld.network.JournalPayloads.Entries.TYPE,
                (payload, context) -> net.ledok.npcsld.client.quest.ClientJournal.handle(payload));
        ClientPlayNetworking.registerGlobalReceiver(net.ledok.npcsld.network.JournalPayloads.Open.TYPE,
                (payload, context) -> net.ledok.npcsld.client.quest.JournalKeys.open());
        ClientPlayNetworking.registerGlobalReceiver(net.ledok.npcsld.network.JournalPayloads.Notice.TYPE,
                (payload, context) -> net.ledok.npcsld.client.quest.QuestNotices.handle(payload));
        ClientPlayNetworking.registerGlobalReceiver(net.ledok.npcsld.network.ReputationPayloads.Standings.TYPE,
                (payload, context) -> net.ledok.npcsld.client.quest.ClientStandings.handle(payload));
        ClientPlayNetworking.registerGlobalReceiver(net.ledok.npcsld.network.QuestEditorPayloads.Answer.TYPE,
                (payload, context) -> net.ledok.npcsld.client.editor.QuestLibrary.handle(payload));
    }
}
