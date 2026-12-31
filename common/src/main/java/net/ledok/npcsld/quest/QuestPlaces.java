package net.ledok.npcsld.quest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Finds what a {@link QuestTarget} points at, in the world as it is now. */
public final class QuestPlaces {
    private QuestPlaces() {}

    public static boolean near(ServerPlayer player, QuestTarget target) {
        Vec3 at = position(player, target);
        return at != null && player.position().distanceToSqr(at) <= target.radius() * target.radius();
    }

    /** Where it is if that is in the player's own dimension, else null. */
    private static @Nullable Vec3 position(ServerPlayer player, QuestTarget target) {
        if (target.isSpot()) {
            return dimension(target).equals(player.level().dimension())
                    ? new Vec3(target.x().orElseThrow(), target.y().orElseThrow(), target.z().orElseThrow()) : null;
        }
        Vec3 best = null;
        for (UUID uuid : npcs(player.server, target)) {
            Entity live = player.serverLevel().getEntity(uuid);
            Vec3 at = null;
            if (live != null) at = live.position();
            else {
                Placements.Placement p = Placements.get(player.server).of(uuid);
                if (p != null && p.at().dimension().equals(player.level().dimension())) at = Vec3.atBottomCenterOf(p.at().pos());
            }
            if (at != null && (best == null || at.distanceToSqr(player.position()) < best.distanceToSqr(player.position()))) best = at;
        }
        return best;
    }

    private static ResourceKey<Level> dimension(QuestTarget target) {
        return target.dimension().map(d -> ResourceKey.create(Registries.DIMENSION, d)).orElse(Level.OVERWORLD);
    }

    /** The NPCs a target means; none for a spot. */
    public static List<UUID> npcs(MinecraftServer server, QuestTarget target) {
        if (target.npc().isPresent()) return List.of(target.npc().get());
        return target.dialog().map(d -> speakers(server, d)).orElse(List.of());
    }

    /** The NPCs through whom a dialog can be reached. */
    public static List<UUID> speakers(MinecraftServer server, ResourceLocation dialog) {
        return Placements.get(server).speaking(QuestIndex.get().leadingTo(dialog));
    }

    /** The reputation of whoever gives a quest: this NPC if it is one of those who do, else the first of them who has one. */
    static Optional<ResourceLocation> reputation(MinecraftServer server, QuestIndex.Quest q, @Nullable UUID giver) {
        if (q.startRef() == null) return Optional.empty();
        Placements placements = Placements.get(server);
        List<UUID> givers = speakers(server, q.startRef().graph());
        if (giver != null && givers.contains(giver)) return placements.of(giver).reputation();
        return givers.stream().flatMap(n -> placements.of(n).reputation().stream()).findFirst();
    }

    /** For the journal: a target as a spot to walk to, an NPC to mark, or both. Of several NPCs, the nearest one. */
    public static Optional<JournalEntry.Place> place(ServerPlayer player, QuestTarget target) {
        if (target.isSpot()) {
            return Optional.of(JournalEntry.Place.at(GlobalPos.of(dimension(target),
                    BlockPos.containing(target.x().orElseThrow(), target.y().orElseThrow(), target.z().orElseThrow()))));
        }
        return nearest(player, npcs(player.server, target)).map(n -> npc(player.server, n));
    }

    public static JournalEntry.Place npc(MinecraftServer server, UUID uuid) {
        Placements.Placement p = Placements.get(server).of(uuid);
        return new JournalEntry.Place(p == null || !QuestSettings.get().shown().distances() ? Optional.empty() : Optional.of(p.at()), Optional.of(uuid));
    }

    /** Of those the player can see at all: one in their dimension before one elsewhere, a near one before a far one. */
    public static Optional<UUID> nearest(ServerPlayer player, List<UUID> npcs) {
        Placements placements = Placements.get(player.server);
        return npcs.stream().filter(n -> placements.visible(n, player)).min(java.util.Comparator.comparingDouble(n -> {
            Placements.Placement p = placements.of(n);
            return p == null || !p.at().dimension().equals(player.level().dimension()) ? Double.MAX_VALUE
                    : p.at().pos().distSqr(player.blockPosition());
        }));
    }
}
