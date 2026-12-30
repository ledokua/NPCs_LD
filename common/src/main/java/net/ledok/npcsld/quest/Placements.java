package net.ledok.npcsld.quest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.UnreadableCondition;
import net.ledok.npcsld.npc.NpcData;
import net.ledok.npcsld.dialog.runtime.AmbientContext;
import net.ledok.npcsld.npc.NpcEntity;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Where every NPC was last seen, stored at {@code world/data/npcs_ld/placements.dat}. An NPC in a chunk nobody has loaded
 * can't be asked anything, and the journal must still name it and show the way.
 */
public final class Placements extends SavedData {
    private static final String NAME = PlayerFlagsData.DATA_DIR + "/placements";

    public record Placement(Component name, Optional<ResourceLocation> dialog, Optional<ResourceLocation> reputation, GlobalPos at,
                            List<Condition> visibleWhen) {
        static final Codec<Placement> CODEC = RecordCodecBuilder.create(i -> i.group(
                ComponentSerialization.CODEC.fieldOf("name").forGetter(Placement::name),
                ResourceLocation.CODEC.optionalFieldOf("dialog").forGetter(Placement::dialog),
                ResourceLocation.CODEC.optionalFieldOf("reputation").forGetter(Placement::reputation),
                GlobalPos.CODEC.fieldOf("at").forGetter(Placement::at),
                UnreadableCondition.KEEPING.listOf().lenientOptionalFieldOf("visible_when", List.of()).forGetter(Placement::visibleWhen)
        ).apply(i, Placement::new));
    }

    private final Map<UUID, Placement> npcs = new LinkedHashMap<>();

    public static Placements get(MinecraftServer server) {
        PlayerFlagsData.ensureDataDir(server);
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(Placements::new, Placements::load, null), NAME);
    }

    static Placements load(CompoundTag tag, HolderLookup.Provider provider) {
        Placements data = new Placements();
        CompoundTag all = tag.getCompound("npcs");
        for (String key : all.getAllKeys()) {
            try {
                UUID uuid = UUID.fromString(key);
                Placement.CODEC.parse(provider.createSerializationContext(NbtOps.INSTANCE), all.get(key))
                        .resultOrPartial(err -> NpcsLd.LOGGER.warn("Forgetting where NPC {} stands: {}", key, err))
                        .ifPresent(p -> data.npcs.put(uuid, p));
            } catch (IllegalArgumentException ignored) { /* not a UUID: nothing of ours */ }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        CompoundTag all = new CompoundTag();
        npcs.forEach((uuid, p) -> Placement.CODEC.encodeStart(provider.createSerializationContext(NbtOps.INSTANCE), p)
                .result().ifPresent(t -> all.put(uuid.toString(), t)));
        tag.put("npcs", all);
        return tag;
    }

    /** From the NPC itself, now and then and whenever its data changed. */
    public void seen(NpcEntity npc) {
        NpcData data = npc.data();
        Placement now = new Placement(npc.getName(), data.dialog(), data.reputation(),
                GlobalPos.of(npc.level().dimension(), npc.blockPosition()), data.visibleWhen());
        if (!now.equals(npcs.put(npc.getUUID(), now))) setDirty();
    }

    /** The NPC is gone for good, not merely unloaded. */
    public void gone(UUID npc) {
        if (npcs.remove(npc) != null) setDirty();
    }

    /**
     * Now and then: an NPC that is not where it was last seen, though all that lives there is loaded, went away without a
     * word — its region was deleted, or put back from a backup. One that only moved is seen again wherever it is.
     */
    void forgetLost(MinecraftServer server) {
        boolean lost = npcs.entrySet().removeIf(e -> {
            ServerLevel level = server.getLevel(e.getValue().at().dimension());
            if (level == null || !level.areEntitiesLoaded(ChunkPos.asLong(e.getValue().at().pos()))) return false;
            for (ServerLevel l : server.getAllLevels()) if (l.getEntity(e.getKey()) != null) return false;
            return true;
        });
        if (lost) setDirty();
    }

    public Map<UUID, Placement> all() { return Collections.unmodifiableMap(npcs); }
    public @Nullable Placement of(UUID npc) { return npcs.get(npc); }

    /** Whether this player may see an NPC: what it asks for holds, or it asks for nothing. An unknown one is simply there. */
    public static boolean visible(List<Condition> when, ServerPlayer player, @Nullable Entity npc) {
        return when.isEmpty() || visible(when, new AmbientContext(player, npc));
    }

    private static boolean visible(List<Condition> when, AmbientContext ctx) {
        ServerPlayer player = ctx.player();
        if (when.isEmpty() || !QuestSettings.get().npcVisibility()) return true;
        if (player.isCreative() && player.hasPermissions(2)) return true; // whoever builds has to find it
        try {
            return when.stream().allMatch(c -> c.test(ctx));
        } catch (RuntimeException e) {
            NpcsLd.LOGGER.error("visible_when of {} failed", ctx.npc(), e);
            return true;
        }
    }

    public boolean visible(UUID npc, ServerPlayer player) {
        Placement p = npcs.get(npc);
        // Its own reputation is remembered with it, for when it is not loaded and can't be asked.
        return p == null || visible(p.visibleWhen, new AmbientContext(player, player.serverLevel().getEntity(npc), p::reputation));
    }

    /** The NPCs that speak one of these dialogs, in the order they were first seen. */
    public List<UUID> speaking(Set<ResourceLocation> dialogs) {
        return npcs.entrySet().stream().filter(e -> e.getValue().dialog().filter(dialogs::contains).isPresent()).map(Map.Entry::getKey).toList();
    }
}
