package net.ledok.npcsld.compat.openpac;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.api.NpcsLdAddon;
import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.action.ActionType;
import net.ledok.npcsld.dialog.action.ActionTypes;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.ConditionType;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import xaero.pac.common.claims.api.SpecialClaimOwners;
import xaero.pac.common.claims.player.api.IPlayerChunkClaimAPI;
import xaero.pac.common.server.api.OpenPACServerAPI;
import xaero.pac.common.server.claims.api.IServerClaimsManagerAPI;
import xaero.pac.common.server.parties.party.api.IPartyManagerAPI;
import xaero.pac.common.server.player.config.api.v2.IPlayerConfigAPI;
import xaero.pac.common.server.player.config.api.v2.IPlayerConfigOptionSpecAPI;
import xaero.pac.common.server.player.config.api.v2.PlayerConfigOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Open Parties and Claims: claims are per-chunk with a single owner (a player, or the server via
 * {@link SpecialClaimOwners#SERVER}), parties are server-side player groups with one-directional
 * allies. Everything below runs on the server through {@code OpenPACServerAPI}; conditions are
 * cheap chunk/party lookups, safe to poll from a Wait For.
 */
public final class OpenPacCompat implements NpcsLdAddon {
    public static final String MOD_ID = "openpartiesandclaims";

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID, path); }

    static OpenPACServerAPI api(DialogContext ctx) {
        return OpenPACServerAPI.get(ctx.player().serverLevel().getServer());
    }

    // ---------------------------------------------------------------- conditions

    public enum Whose {
        ANY, OWN, PARTY, ALLY, SERVER, WILDERNESS;
        public static final Codec<Whose> CODEC = Codecs.lowercaseEnum(Whose.class);
    }

    /**
     * Who owns the chunk the player is standing in. {@code party} is the player's own claim or a fellow
     * party member's; {@code ally} means the claim owner's party has allied the player's party (OPAC's
     * trust direction — allies are one-directional); {@code wilderness} is an unclaimed chunk.
     */
    public record InClaimCondition(Whose whose) implements Condition {
        public static final MapCodec<InClaimCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Whose.CODEC.optionalFieldOf("whose", Whose.ANY).forGetter(InClaimCondition::whose)
        ).apply(i, InClaimCondition::new));

        @Override public ConditionType<?> type() { return IN_CLAIM; }

        @Override
        public boolean test(DialogContext ctx) {
            ServerPlayer player = ctx.player();
            IPlayerChunkClaimAPI claim = api(ctx).getServerClaimsManager()
                    .get(player.serverLevel().dimension().location(), player.chunkPosition());
            if (claim == null) return whose == Whose.WILDERNESS;
            UUID owner = claim.getPlayerId();
            return switch (whose) {
                case ANY -> true;
                case WILDERNESS -> false;
                case OWN -> owner.equals(player.getUUID());
                case SERVER -> SpecialClaimOwners.SERVER.equals(owner);
                case PARTY -> {
                    if (owner.equals(player.getUUID())) yield true;
                    var party = api(ctx).getPartyManager().getPartyByMember(player.getUUID());
                    yield party != null && party.getMemberInfo(owner) != null;
                }
                case ALLY -> {
                    IPartyManagerAPI parties = api(ctx).getPartyManager();
                    var ownerParty = parties.getPartyByMember(owner);
                    var playerParty = parties.getPartyByMember(player.getUUID());
                    yield ownerParty != null && playerParty != null && ownerParty.isAlly(playerParty.getId());
                }
            };
        }
    }

    /**
     * How many chunks the player has claimed (or forceloaded). A counting condition: behind a Wait For it
     * means "claim {@code amount} MORE chunks from now" — the "go claim your first chunk" tutorial step,
     * correct even for players who already own land. In a plain Condition node it is the absolute total.
     */
    public record ClaimCountCondition(int amount, boolean forceload)
            implements Condition, net.ledok.npcsld.dialog.condition.CountingCondition {
        public static final MapCodec<ClaimCountCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(ClaimCountCondition::amount),
                Codec.BOOL.optionalFieldOf("forceload", false).forGetter(ClaimCountCondition::forceload)
        ).apply(i, ClaimCountCondition::new));

        @Override public ConditionType<?> type() { return CLAIM_COUNT; }

        @Override
        public long count(DialogContext ctx) {
            IServerClaimsManagerAPI claims = api(ctx).getServerClaimsManager();
            // getPlayerInfo creates an entry for unknown ids, so probe first.
            if (!claims.hasPlayerInfo(ctx.player().getUUID())) return 0;
            var info = claims.getPlayerInfo(ctx.player().getUUID());
            return forceload ? info.getForceloadCount() : info.getClaimCount();
        }

        @Override public boolean test(DialogContext ctx) { return count(ctx) >= amount; }
    }

    // ---------------------------------------------------------------- claim-event counting

    /**
     * Successful CLAIM actions per player, fed by OPAC's claim-action listener. In memory since server
     * start, like {@code cast_spell}'s counter. The listener registers lazily on first use — safe,
     * because only growth after a wait_for arms matters and the baseline reads this same counter.
     */
    static final java.util.Map<UUID, Long> CLAIMS_MADE = new java.util.concurrent.ConcurrentHashMap<>();
    private static boolean listenerArmed;

    private static void armListener(DialogContext ctx) {
        if (listenerArmed) return; // server thread only, no race
        listenerArmed = true;
        api(ctx).getServerClaimsManager().getActionListenerManager().register(
                new xaero.pac.common.server.claims.action.listener.api.IClaimActionListenerAPI() {
                    @Override public String getName() { return NpcsLd.MOD_ID; }
                    @Override
                    public xaero.pac.common.server.claims.action.listener.override.api.ClaimActionPermissionOverride
                    overrideClaimingActionPermission(UUID playerId, ResourceLocation dim, int x, int z,
                            xaero.pac.common.claims.action.api.ClaimingAction action,
                            IServerClaimsManagerAPI claimsManager,
                            xaero.pac.common.server.claims.action.listener.override.api.ClaimActionPermissionOverride currentOverride,
                            net.minecraft.server.MinecraftServer server) {
                        return currentOverride;
                    }
                    @Override
                    public void handleSuccessfulClaimingAction(UUID playerId, ResourceLocation dim, int x, int z,
                            xaero.pac.common.claims.action.api.ClaimingAction action,
                            IServerClaimsManagerAPI claimsManager, net.minecraft.server.MinecraftServer server) {
                        if (action == xaero.pac.common.claims.action.api.ClaimingAction.CLAIM)
                            CLAIMS_MADE.merge(playerId, 1L, Long::sum);
                    }
                });
    }

    /**
     * {@code amount} successful chunk claims, counted from when the wait_for arms — claim <em>events</em>,
     * not the net total, so a player at their claim limit can unclaim and reclaim to pass (which
     * {@code claim_count} can never see: its net growth stays zero). Wait_for-only: the counter has no
     * meaningful lifetime total, so {@code test} stays false and the condition is inert elsewhere.
     */
    public record ChunksClaimedCondition(int amount)
            implements Condition, net.ledok.npcsld.dialog.condition.CountingCondition,
                       net.ledok.npcsld.dialog.condition.WaitOnlyCondition {
        public static final MapCodec<ChunksClaimedCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("amount", 1).forGetter(ChunksClaimedCondition::amount)
        ).apply(i, ChunksClaimedCondition::new));

        @Override public ConditionType<?> type() { return CHUNKS_CLAIMED; }

        @Override
        public long count(DialogContext ctx) {
            armListener(ctx);
            return CLAIMS_MADE.getOrDefault(ctx.player().getUUID(), 0L);
        }

        @Override public boolean test(DialogContext ctx) { return false; }
    }

    // ---------------------------------------------------------------- actions

    /**
     * Adjusts the player's bonus claim/forceload allowance in their OPAC player config — "+5 claimable
     * chunks" as a quest reward. Deltas, so repeated rewards stack; negatives take the bonus back
     * (already-claimed chunks stay claimed, OPAC just blocks new claims while over the limit).
     */
    public record BonusClaimsAction(int claims, int forceloads) implements Action {
        public static final MapCodec<BonusClaimsAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.INT.optionalFieldOf("claims", 0).forGetter(BonusClaimsAction::claims),
                Codec.INT.optionalFieldOf("forceloads", 0).forGetter(BonusClaimsAction::forceloads)
        ).apply(i, BonusClaimsAction::new));

        @Override public ActionType<?> type() { return BONUS_CLAIMS; }

        @Override
        public void execute(DialogContext ctx) {
            IPlayerConfigAPI config = api(ctx).getPlayerConfigManager().getLoadedConfig(ctx.player().getUUID());
            if (claims != 0) bump(config, PlayerConfigOptions.BONUS_CHUNK_CLAIMS, claims);
            if (forceloads != 0) bump(config, PlayerConfigOptions.BONUS_CHUNK_FORCELOADS, forceloads);
        }

        private static void bump(IPlayerConfigAPI config, IPlayerConfigOptionSpecAPI<Integer> option, int delta) {
            var result = config.tryToSet(option, config.getEffective(option) + delta);
            if (result != IPlayerConfigAPI.SetResult.SUCCESS && result != IPlayerConfigAPI.SetResult.DEFAULTED)
                NpcsLd.LOGGER.warn("OPAC rejected setting {} ({})", option.getId(), result);
        }
    }

    /**
     * Unclaims every chunk the player owns (optionally only in one dimension) — tutorial cleanup, so
     * practice claims don't litter the map. Direct unclaim, no distance/limit rules; forceloads vanish
     * with their claims. Server claims and other players' chunks are untouched.
     */
    public record UnclaimAllAction(String dimension) implements Action {
        public static final MapCodec<UnclaimAllAction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.optionalFieldOf("dimension", "").forGetter(UnclaimAllAction::dimension)
        ).apply(i, UnclaimAllAction::new));

        @Override public ActionType<?> type() { return UNCLAIM_ALL; }

        @Override
        public void execute(DialogContext ctx) {
            IServerClaimsManagerAPI claims = api(ctx).getServerClaimsManager();
            UUID target = ctx.player().getUUID();
            if (!claims.hasPlayerInfo(target)) return;
            ResourceLocation only = dimension.isEmpty() ? null : ResourceLocation.tryParse(dimension);
            // Snapshot before unclaiming: unclaim mutates the lists the streams walk.
            record Claimed(ResourceLocation dim, ChunkPos pos) {}
            List<Claimed> all = new ArrayList<>();
            claims.getPlayerInfo(target).getStream().forEach(byDimension -> {
                if (only != null && !only.equals(byDimension.getKey())) return;
                byDimension.getValue().getStream().forEach(list ->
                        list.getStream().forEach(pos -> all.add(new Claimed(byDimension.getKey(), pos))));
            });
            for (Claimed c : all) claims.unclaim(c.dim(), c.pos().x, c.pos().z);
        }
    }

    // ---------------------------------------------------------------- registration

    public static final ConditionType<InClaimCondition> IN_CLAIM = new ConditionType<>(InClaimCondition.CODEC);
    public static final ConditionType<ClaimCountCondition> CLAIM_COUNT = new ConditionType<>(ClaimCountCondition.CODEC);
    public static final ConditionType<ChunksClaimedCondition> CHUNKS_CLAIMED = new ConditionType<>(ChunksClaimedCondition.CODEC);
    public static final ActionType<BonusClaimsAction> BONUS_CLAIMS = new ActionType<>(BonusClaimsAction.CODEC);
    public static final ActionType<UnclaimAllAction> UNCLAIM_ALL = new ActionType<>(UnclaimAllAction.CODEC);

    @Override
    public void register() {
        ConditionTypes.REGISTRY.register(id("in_claim"), IN_CLAIM);
        ConditionTypes.REGISTRY.register(id("claim_count"), CLAIM_COUNT);
        ConditionTypes.REGISTRY.register(id("chunks_claimed"), CHUNKS_CLAIMED);
        ActionTypes.REGISTRY.register(id("bonus_claims"), BONUS_CLAIMS);
        ActionTypes.REGISTRY.register(id("unclaim_all"), UNCLAIM_ALL);
        // The claims manager (and our lazily armed listener with it) dies with the server.
        net.ledok.npcsld.api.ServerEvents.SERVER_STOPPED.add(() -> { CLAIMS_MADE.clear(); listenerArmed = false; });
    }
}
