package net.ledok.npcsld.client;

import net.ledok.vectorlib.client.render.HudRenderStage;
import net.ledok.vectorlib.client.render.RenderEvents;

/** Loader-agnostic client init. */
public final class NpcsLdClient {
    private NpcsLdClient() {}
    /** Set by the HUD stage each frame it draws; the screen stage clears it after reading. */
    private static boolean hudFrame;

    /** Per-frame client work: the dialog overlay (auto-continue, leash) and NPC bubbles. */
    private static void frame(float partialTick) {
        ClientDialogState.tickOverlay(partialTick);
        net.ledok.npcsld.client.npc.NpcBubbles.tick();
        net.ledok.npcsld.client.quest.QuestTrackerHud.frame();
        net.ledok.npcsld.client.quest.QuestNotices.frame();
    }

    /**
     * Every client tick, from the loader glue: client-reported wait_for watches. Not a render pass — screens and mods
     * that skip the HUD (Xaero's world map) would stop a wait for that very screen from ever seeing it.
     */
    public static void clientTick() {
        net.ledok.npcsld.client.watch.ClientWatches.tick();
        net.ledok.npcsld.client.quest.JournalKeys.tick();
        net.ledok.npcsld.client.npc.NpcRenderer.keepDummiesOf(net.minecraft.client.Minecraft.getInstance().level);
    }

    /**
     * A left click on any open screen, before the screen sees it; true = the dialog used it (the screen must not).
     * Only on screens: in the world, left clicks stay the player's — pinned lines also run free-walk quests.
     */
    public static boolean screenClick(int button) {
        return button == 0 && ClientDialogState.clickToContinue();
    }


    public static void init() {
        // Registry-aware dialog serialization while a world is open (dedicated servers included).
        net.ledok.npcsld.dialog.DialogManager.clientRegistries(() -> {
            var level = net.minecraft.client.Minecraft.getInstance().level;
            return level != null ? level.registryAccess() : null;
        });
        net.ledok.npcsld.client.dialog.InlineIcons.register();
        net.ledok.vectorlib.client.text.TextSizes.register();
        RenderEvents.onHudRender(HudRenderStage.OVERLAY, ctx -> {
            hudFrame = true;
            frame(ctx.partialTick());
        });
        // Full-screen screens that skip the HUD (Xaero's world map) never reach the stage above, so a wait for that
        // very screen would never see it: after such a screen draws, the frame's work runs here instead.
        RenderEvents.onHudRender(HudRenderStage.SCREEN, ctx -> {
            if (!hudFrame) frame(ctx.partialTick());
            hudFrame = false;
        });
        // The stage above is dead outside a world, so it can never notice the world went away.
        net.ledok.vectorlib.client.ClientEvents.DISCONNECTED.add(ClientDialogState::onDisconnected);
        net.ledok.vectorlib.client.ClientEvents.DISCONNECTED.add(net.ledok.npcsld.client.editor.LangKeys::clear);
        net.ledok.vectorlib.client.ClientEvents.DISCONNECTED.add(net.ledok.npcsld.client.quest.ClientJournal::onDisconnected);
        net.ledok.vectorlib.client.ClientEvents.DISCONNECTED.add(net.ledok.npcsld.client.editor.GraphEditorScreen::onDisconnected);
        net.ledok.vectorlib.client.ClientEvents.DISCONNECTED.add(net.ledok.npcsld.client.npc.NpcRenderer::onDisconnected);
        net.ledok.vectorlib.client.ClientEvents.DISCONNECTED.add(net.ledok.npcsld.client.npc.NpcSkins::onDisconnected);
        // Screens the screen_open condition can name without knowing class names.
        net.ledok.npcsld.client.watch.ClientScreenAliases.register("inventory",
                s -> s instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen);
        net.ledok.npcsld.client.watch.ClientScreenAliases.register("npcs_ld:journal",
                s -> s instanceof net.ledok.npcsld.client.quest.QuestJournalScreen);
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
        if (platform.isModLoaded("combat_roll"))
            new net.ledok.npcsld.compat.combatroll.CombatRollClient().registerClient();
        if (platform.isModLoaded("waystones"))
            new net.ledok.npcsld.compat.waystones.WaystonesClient().registerClient();
        if (platform.isModLoaded("openpartiesandclaims"))
            new net.ledok.npcsld.compat.openpac.OpenPacClient().registerClient();
    }
}
