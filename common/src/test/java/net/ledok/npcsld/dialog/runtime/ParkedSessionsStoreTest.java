package net.ledok.npcsld.dialog.runtime;

import net.ledok.npcsld.NpcsLd;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The parked-conversation stack: LIFO order, the size cap, same-graph superseding, and NBT stability. */
class ParkedSessionsStoreTest {
    private static final UUID PLAYER = UUID.fromString("5a3b0a61-1c1e-4a5f-9d2e-000000000042");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static ParkedSessionsData.Parked parked(String graph, String wait) {
        return new ParkedSessionsData.Parked(ResourceLocation.parse(graph), Optional.empty(), Optional.empty(),
                List.of(), Optional.of(wait), Optional.empty(), -1, List.of(), new Vec3(0, 64, 0), Level.OVERWORLD, false, Optional.empty(), false, Optional.empty());
    }

    private static ParkedSessionsData.Parked errand(String errand) {
        return new ParkedSessionsData.Parked(ResourceLocation.parse("world:quests"), Optional.empty(), Optional.empty(),
                List.of(), Optional.of("s"), Optional.empty(), -1, List.of(), new Vec3(0, 64, 0), Level.OVERWORLD, false, Optional.of(errand), true, Optional.of("advanced"));
    }

    /** A quest whose walk were dropped for want of room could never go on. */
    @Test
    void walksOfQuestsDoNotCountAgainstTheCap() {
        ParkedSessionsData data = new ParkedSessionsData();
        for (int i = 0; i < 12; i++) data.push(PLAYER, errand("quest_" + i + "@1"));
        for (int i = 0; i < 10; i++) data.push(PLAYER, parked("world:talk_" + i, "wait"));
        assertEquals(20, data.view().get(PLAYER).size());
        assertEquals(12, data.view().get(PLAYER).stream().filter(p -> p.errand().isPresent()).count());
    }

    @Test
    void aWalkFromAnEarlierStepGivesWay() {
        ParkedSessionsData data = new ParkedSessionsData();
        data.push(PLAYER, errand("quest@1"));
        data.push(PLAYER, errand("quest_b@1"));
        data.push(PLAYER, errand("quest@2"));
        assertEquals(List.of("quest_b@1", "quest@2"), data.view().get(PLAYER).stream().map(p -> p.errand().orElseThrow()).toList());
        assertEquals(data.view(), ParkedSessionsData.load(data.save(new CompoundTag(), null), null).view(), "with the port it goes on from");
    }

    @Test
    void stackIsLifoAndClears() {
        ParkedSessionsData data = new ParkedSessionsData();
        data.push(PLAYER, parked("world:quest_a", "wait_1"));
        data.push(PLAYER, parked("world:quest_b", "wait_2"));
        assertEquals("world:quest_b", data.peek(PLAYER).graph().toString());
        assertEquals("world:quest_b", data.pop(PLAYER).graph().toString());
        assertEquals("world:quest_a", data.pop(PLAYER).graph().toString());
        assertNull(data.pop(PLAYER));
        data.push(PLAYER, parked("world:quest_a", "wait_1"));
        assertEquals(1, data.clear(PLAYER).size());
        assertTrue(data.clear(PLAYER).isEmpty());
        assertNull(data.peek(PLAYER));
    }

    @Test
    void oldestIsDroppedBeyondTheCap() {
        ParkedSessionsData data = new ParkedSessionsData();
        for (int i = 0; i < 10; i++) data.push(PLAYER, parked("world:quest_" + i, "wait"));
        assertEquals(8, data.view().get(PLAYER).size());
        assertEquals("world:quest_2", data.view().get(PLAYER).get(0).graph().toString()); // 0 and 1 dropped
        assertEquals("world:quest_9", data.peek(PLAYER).graph().toString());
    }

    @Test
    void freshStartSupersedesParkedCopiesOfTheSameGraph() {
        ParkedSessionsData data = new ParkedSessionsData();
        data.push(PLAYER, parked("world:quest_a", "wait_1"));
        data.push(PLAYER, parked("world:quest_b", "wait_2"));
        data.push(PLAYER, parked("world:quest_a", "wait_3"));
        data.dropGraph(PLAYER, ResourceLocation.parse("world:quest_a"));
        assertEquals(1, data.view().get(PLAYER).size());
        assertEquals("world:quest_b", data.peek(PLAYER).graph().toString());
    }

    @Test
    void saveLoadRoundTripsTheStackInOrder() {
        ParkedSessionsData data = new ParkedSessionsData();
        data.push(PLAYER, parked("world:quest_a", "wait_1"));
        data.push(PLAYER, parked("world:quest_b", "wait_2"));
        CompoundTag saved = data.save(new CompoundTag(), null);
        ParkedSessionsData back = ParkedSessionsData.load(saved, null);
        assertEquals(data.view(), back.view());
        assertEquals("world:quest_b", back.peek(PLAYER).graph().toString());
    }

    /** One unreleased build stored a single compound per player; it must still load, as a one-deep stack. */
    @Test
    void loadsLegacySingleRecordFormat() {
        ParkedSessionsData.Parked p = parked("world:quest_a", "wait_1");
        CompoundTag players = new CompoundTag();
        players.put(PLAYER.toString(), ParkedSessionsData.Parked.CODEC.encodeStart(NbtOps.INSTANCE, p).getOrThrow());
        CompoundTag tag = new CompoundTag();
        tag.put("players", players);
        ParkedSessionsData back = ParkedSessionsData.load(tag, null);
        assertEquals(List.of(p), back.view().get(PLAYER));
    }
}
