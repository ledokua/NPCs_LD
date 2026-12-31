package net.ledok.npcsld.dialog;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.runtime.ParkedSessionsData;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The parked-conversation record is world save data: its NBT shape must stay stable, and every
 * optional field must keep its default so old records load after the format grows.
 */
class ParkedSessionCodecTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static ParkedSessionsData.Parked full() {
        return new ParkedSessionsData.Parked(
                ResourceLocation.parse("world:quest_mayor"),
                Optional.of(UUID.fromString("5a3b0a61-1c1e-4a5f-9d2e-000000000042")),
                Optional.of(ResourceLocation.parse("npcs_ld:parchment")),
                List.of("group_1", "group_2"),
                Optional.of("wait_for_3"), Optional.of("hello_2"),
                600, List.of(3L, 0L),
                new Vec3(12.5, 64, -7.25), Level.NETHER, true,
                Optional.of("wolves@2"), true, Optional.of("advanced"));
    }

    @Test
    void roundTripsThroughNbt() {
        ParkedSessionsData.Parked parked = full();
        Tag tag = ParkedSessionsData.Parked.CODEC.encodeStart(NbtOps.INSTANCE, parked).getOrThrow();
        ParkedSessionsData.Parked back = ParkedSessionsData.Parked.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
        assertEquals(parked, back);
    }

    @Test
    void defaultsAreOmittedAndReadBack() {
        // The common record: a wait that runs forever, at the graph root, in the overworld.
        ParkedSessionsData.Parked parked = new ParkedSessionsData.Parked(
                ResourceLocation.parse("world:quest_mayor"), Optional.empty(), Optional.empty(),
                List.of(), Optional.of("wait_for_3"), Optional.empty(),
                -1, List.of(), new Vec3(0, 64, 0), Level.OVERWORLD, false, Optional.empty(), false, Optional.empty());
        CompoundTag tag = (CompoundTag) ParkedSessionsData.Parked.CODEC.encodeStart(NbtOps.INSTANCE, parked).getOrThrow();
        assertFalse(tag.contains("npc"));
        assertFalse(tag.contains("style"));
        assertFalse(tag.contains("groups"));
        assertFalse(tag.contains("line"));
        assertFalse(tag.contains("remaining"));
        assertFalse(tag.contains("progress"));
        assertFalse(tag.contains("dimension"));
        assertFalse(tag.contains("respawned_away"));
        assertFalse(tag.contains("errand"));
        assertFalse(tag.contains("fresh"));
        assertFalse(tag.contains("port"));
        assertEquals(parked, ParkedSessionsData.Parked.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow());
    }
}
