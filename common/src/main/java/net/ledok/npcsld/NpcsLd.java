package net.ledok.npcsld;

import net.ledok.npcsld.dialog.action.ActionTypes;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.ledok.npcsld.dialog.node.NodeTypes;
import net.ledok.npcsld.npc.NpcsLdEntities;
import net.ledok.npcsld.npc.NpcsLdItems;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Loader-agnostic entry point; each loader module calls {@link #init()}. */
public final class NpcsLd {
    public static final String MOD_ID = "npcs_ld";
    public static final Logger LOGGER = LoggerFactory.getLogger("NPCs_LD");

    private NpcsLd() {}

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    /**
     * Loader glue: a player leaves, on the server thread and just before their player file is written. What we keep of them
     * is written with it, so that a crash later can't bring back one without the other.
     */
    public static void onPlayerLeaves(net.minecraft.server.level.ServerPlayer player) {
        net.ledok.npcsld.dialog.runtime.DialogSessions.onDisconnect(player);
        net.ledok.npcsld.quest.QuestHooks.onDisconnect(player);
        var id = player.getUUID();
        net.ledok.npcsld.dialog.PlayerFlagsData.onDisconnect(player.server, id);
        net.ledok.npcsld.dialog.runtime.ParkedSessionsData.onDisconnect(player.server, id);
        net.ledok.npcsld.quest.PlayerQuests.onDisconnect(player.server, id);
        net.ledok.npcsld.reputation.ReputationData.onDisconnect(player.server, id);
    }

    /** Registers the codec type registries only (no game registries); safe in unit tests. */
    public static void bootstrapTypes() {
        NodeTypes.bootstrap();
        ConditionTypes.bootstrap();
        ActionTypes.bootstrap();
    }

    public static void init() {
        bootstrapTypes();
        // Eager class-load: both loaders' SERVER_STOPPING hooks are the first thing to touch this when no
        // damage was dealt all session, and a jar swapped under a running server makes that late first
        // read die with a ZipException in the shutdown log.
        net.ledok.npcsld.dialog.runtime.DamageTally.clear();
        net.ledok.npcsld.api.ServerEvents.SERVER_STOPPED.add(net.ledok.npcsld.quest.QuestJournal::onServerStopped);
        // Compat with other MultiLoader mods lives in common (loader-specific compat is in each loader
        // module). The class is only loaded inside its guard, so a missing mod never trips classloading.
        var platform = net.ledok.vectorlib.platform.Services.PLATFORM;
        if (platform.isModLoaded("busylib"))
            new net.ledok.npcsld.compat.busylib.BusyLibCompat().register();
        if (platform.isModLoaded("puffish_skills"))
            new net.ledok.npcsld.compat.puffish.PuffishCompat().register();
        if (platform.isModLoaded("ftbquests"))
            new net.ledok.npcsld.compat.ftbquests.FtbQuestsCompat().register();
        if (platform.isModLoaded("spell_engine"))
            new net.ledok.npcsld.compat.spellengine.SpellEngineCompat().register();
        if (platform.isModLoaded("combat_roll"))
            new net.ledok.npcsld.compat.combatroll.CombatRollCompat().register();
        if (platform.isModLoaded("waystones"))
            new net.ledok.npcsld.compat.waystones.WaystonesCompat().register();
        if (platform.isModLoaded("dungeon_difficulty"))
            new net.ledok.npcsld.compat.dungeondifficulty.DungeonDifficultyCompat().register();
        if (platform.isModLoaded("openpartiesandclaims"))
            new net.ledok.npcsld.compat.openpac.OpenPacCompat().register();
        NpcsLdEntities.register();
        NpcsLdItems.register();
        LOGGER.info("NPCs_LD initialized: {} node types, {} condition types, {} action types",
                NodeTypes.all().size(), ConditionTypes.all().size(), ActionTypes.all().size());
    }
}
