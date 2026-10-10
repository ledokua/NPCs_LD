package net.ledok.npcsld.neoforge.client;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.api.NpcsLdClientAddon;
import net.ledok.npcsld.client.NpcsLdClient;
import net.ledok.npcsld.client.dialog.DialogStyles;
import net.ledok.npcsld.client.npc.NpcRenderer;
import net.ledok.npcsld.npc.NpcsLdEntities;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

import java.util.ServiceLoader;

/** Client-only mod instance; never constructed on a dedicated server. */
@Mod(value = NpcsLd.MOD_ID, dist = Dist.CLIENT)
public final class NpcsLdNeoForgeClient {
    public NpcsLdNeoForgeClient(IEventBus modBus) {
        NpcsLdClient.init();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.client.event.ClientTickEvent.Post e) -> NpcsLdClient.clientTick());
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre e) -> {
                    if (NpcsLdClient.screenClick(e.getButton())) e.setCanceled(true);
                });
        // Addons register editor forms (and palette entries) as ServiceLoader providers of NpcsLdClientAddon.
        ServiceLoader.load(NpcsLdClientAddon.class).forEach(NpcsLdClientAddon::registerClient);
        modBus.addListener((net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent e) ->
                e.register(net.ledok.npcsld.client.NpcsLdKeys.TOGGLE_PINNED));
        modBus.addListener((RegisterClientReloadListenersEvent e) -> {
            e.registerReloadListener(DialogStyles.get());
            e.registerReloadListener(net.ledok.npcsld.client.dialog.InlineTextures.RELOAD);
        });
        modBus.addListener((EntityRenderersEvent.RegisterRenderers e) -> e.registerEntityRenderer(NpcsLdEntities.npc(), NpcRenderer::new));
    }
}
