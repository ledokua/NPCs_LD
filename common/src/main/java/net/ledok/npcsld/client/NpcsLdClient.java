package net.ledok.npcsld.client;

import net.ledok.vectorlib.client.render.HudRenderStage;
import net.ledok.vectorlib.client.render.RenderEvents;

/** Loader-agnostic client init. */
public final class NpcsLdClient {
    private NpcsLdClient() {}

    public static void init() {
        // Registry-aware dialog serialization while a world is open (dedicated servers included).
        net.ledok.npcsld.dialog.DialogManager.clientRegistries(() -> {
            var level = net.minecraft.client.Minecraft.getInstance().level;
            return level != null ? level.registryAccess() : null;
        });
        net.ledok.npcsld.client.dialog.InlineIcons.register();
        net.ledok.vectorlib.client.text.TextSizes.register();
        RenderEvents.onHudRender(HudRenderStage.OVERLAY, ctx -> {
            ClientDialogState.tickOverlay(ctx.partialTick());
            net.ledok.npcsld.client.npc.NpcBubbles.tick();
            net.ledok.npcsld.client.watch.ClientWatches.tick();
        });
        // The stage above is dead outside a world, so it can never notice the world went away.
        net.ledok.vectorlib.client.ClientEvents.DISCONNECTED.add(ClientDialogState::onDisconnected);
        net.ledok.vectorlib.client.ClientEvents.DISCONNECTED.add(net.ledok.npcsld.client.editor.LangKeys::clear);
        // Screens the screen_open condition can name without knowing class names.
        net.ledok.npcsld.client.watch.ClientScreenAliases.register("inventory",
                s -> s instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen);
        // Editor pickers for the client-reported conditions: every key mapping on this client (vanilla and
        // modded), labelled with its translated name and current binding; and the registered screen aliases.
        net.ledok.npcsld.client.editor.SuggestionPicker.register("@keys",
                () -> java.util.Arrays.stream(net.minecraft.client.Minecraft.getInstance().options.keyMappings)
                        .map(net.minecraft.client.KeyMapping::getName).sorted().toList(),
                name -> {
                    var km = net.ledok.npcsld.client.watch.ClientWatches.byName(name);
                    if (km == null) return null;
                    return net.minecraft.client.resources.language.I18n.get(name)
                            + " — " + km.getTranslatedKeyMessage().getString();
                });
        net.ledok.npcsld.client.editor.SuggestionPicker.register("@screens",
                net.ledok.npcsld.client.watch.ClientScreenAliases::ids);
        // Screen parts other mods named for spotlights (VectorLib's catalog), labelled with what they are.
        net.ledok.npcsld.client.editor.SuggestionPicker.register("@ui_parts",
                () -> net.ledok.vectorlib.client.presentation.Spotlight.parts().stream()
                        .map(net.ledok.vectorlib.client.presentation.Spotlight.Part::id).toList(),
                id -> net.ledok.vectorlib.client.presentation.Spotlight.parts().stream().filter(p -> p.id().equals(id))
                        .findFirst().map(p -> p.label().getString()).orElse(null));
        // Editor forms for the common-level compat; same guard-then-load pattern as NpcsLd.init().
        var platform = net.ledok.vectorlib.platform.Services.PLATFORM;
        // The give-item form only grows its power-level field if the scaler is set before the Forms class
        // loads. NeoForge doesn't promise which of the two @Mod entrypoints constructs first, so set it
        // here too — register() just assigns a static field, and doing it twice is harmless.
        if (platform.isModLoaded("dungeon_difficulty"))
            new net.ledok.npcsld.compat.dungeondifficulty.DungeonDifficultyCompat().register();
        if (platform.isModLoaded("busylib"))
            new net.ledok.npcsld.compat.busylib.BusyLibClient().registerClient();
        if (platform.isModLoaded("puffish_skills"))
            new net.ledok.npcsld.compat.puffish.PuffishClient().registerClient();
        if (platform.isModLoaded("ftbquests"))
            new net.ledok.npcsld.compat.ftbquests.FtbQuestsClient().registerClient();
        if (platform.isModLoaded("spell_engine"))
            new net.ledok.npcsld.compat.spellengine.SpellEngineClient().registerClient();
        if (platform.isModLoaded("waystones"))
            new net.ledok.npcsld.compat.waystones.WaystonesClient().registerClient();
        if (platform.isModLoaded("openpartiesandclaims"))
            new net.ledok.npcsld.compat.openpac.OpenPacClient().registerClient();
    }
}
