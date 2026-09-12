package net.ledok.npcsld.dialog;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.KeyCondition;
import net.ledok.npcsld.dialog.condition.MenuOpenCondition;
import net.ledok.npcsld.dialog.condition.NpcDistanceCondition;
import net.ledok.npcsld.dialog.condition.ScreenOpenCondition;
import net.ledok.npcsld.dialog.condition.TalkedAgainCondition;
import net.ledok.npcsld.dialog.condition.UsingItemCondition;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Codec round-trips for the wait_for-oriented conditions (menu_open, using_item, talked_again, npc_distance). */
class QuestConditionsCodecTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static Condition roundTrip(Condition c) {
        JsonElement json = Condition.CODEC.encodeStart(JsonOps.INSTANCE, c).getOrThrow();
        return Condition.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
    }

    @Test
    void menuOpenRoundTrips() {
        MenuOpenCondition any = assertInstanceOf(MenuOpenCondition.class, roundTrip(new MenuOpenCondition(Optional.empty())));
        assertTrue(any.menu().isEmpty());
        MenuOpenCondition crafting = assertInstanceOf(MenuOpenCondition.class, roundTrip(
                new MenuOpenCondition(Optional.of(ResourceLocation.withDefaultNamespace("crafting")))));
        assertEquals("minecraft:crafting", crafting.menu().orElseThrow().toString());
    }

    @Test
    void usingItemParsesItemAndTag() {
        UsingItemCondition bow = assertInstanceOf(UsingItemCondition.class, roundTrip(Condition.CODEC.parse(JsonOps.INSTANCE,
                JsonParser.parseString("""
                        {"type": "npcs_ld:using_item", "item": "minecraft:bow", "min_ticks": 20}""")).getOrThrow()));
        assertEquals("minecraft:bow", bow.itemString());
        assertEquals(20, bow.minTicks());

        UsingItemCondition any = assertInstanceOf(UsingItemCondition.class, roundTrip(
                new UsingItemCondition(Optional.empty(), 1)));
        assertEquals("", any.itemString());
        assertEquals(1, any.minTicks());
    }

    @Test
    void talkedAgainRoundTrips() {
        assertInstanceOf(TalkedAgainCondition.class, roundTrip(new TalkedAgainCondition()));
    }

    @Test
    void npcDistanceRoundTrips() {
        NpcDistanceCondition near = assertInstanceOf(NpcDistanceCondition.class, roundTrip(NpcDistanceCondition.within(12.5)));
        assertEquals(0, near.min());
        assertEquals(12.5, near.max());

        NpcDistanceCondition far = assertInstanceOf(NpcDistanceCondition.class, roundTrip(new NpcDistanceCondition(10, Double.MAX_VALUE)));
        assertEquals(10, far.min());
        assertEquals(Double.MAX_VALUE, far.max());
    }

    @Test
    void keyRoundTrips() {
        KeyCondition key = assertInstanceOf(KeyCondition.class, roundTrip(new KeyCondition("key.zoomify.zoom", 40)));
        assertEquals("key.zoomify.zoom", key.key());
        assertEquals(40, key.heldTicks());
        KeyCondition press = assertInstanceOf(KeyCondition.class, roundTrip(Condition.CODEC.parse(JsonOps.INSTANCE,
                JsonParser.parseString("""
                        {"type": "npcs_ld:key", "key": "key.inventory"}""")).getOrThrow()));
        assertEquals(1, press.heldTicks());
    }

    @Test
    void blockBrokenParsesIdAndTag() {
        var byTag = assertInstanceOf(net.ledok.npcsld.dialog.condition.BlockBrokenCondition.class,
                roundTrip(Condition.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                        {"type": "npcs_ld:block_broken", "block": "#minecraft:logs", "amount": 5}""")).getOrThrow()));
        assertEquals("#minecraft:logs", byTag.blockString());
        assertEquals(5, byTag.amount());
        var byId = assertInstanceOf(net.ledok.npcsld.dialog.condition.BlockBrokenCondition.class,
                roundTrip(Condition.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                        {"type": "npcs_ld:block_broken", "block": "minecraft:stone"}""")).getOrThrow()));
        assertEquals("minecraft:stone", byId.blockString());
        assertEquals(1, byId.amount());
    }

    @Test
    void entityKilledParsesIdAndTag() {
        var byTag = assertInstanceOf(net.ledok.npcsld.dialog.condition.EntityKilledCondition.class,
                roundTrip(Condition.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                        {"type": "npcs_ld:entity_killed", "entity": "#minecraft:skeletons", "amount": 3}""")).getOrThrow()));
        assertEquals("#minecraft:skeletons", byTag.entityString());
        assertEquals(3, byTag.amount());
        var byId = assertInstanceOf(net.ledok.npcsld.dialog.condition.EntityKilledCondition.class,
                roundTrip(Condition.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                        {"type": "npcs_ld:entity_killed", "entity": "minecraft:zombie"}""")).getOrThrow()));
        assertEquals("minecraft:zombie", byId.entityString());
        assertEquals(1, byId.amount());
    }

    @Test
    void screenOpenRoundTrips() {
        ScreenOpenCondition any = assertInstanceOf(ScreenOpenCondition.class, roundTrip(new ScreenOpenCondition("")));
        assertEquals("", any.screen());
        ScreenOpenCondition book = assertInstanceOf(ScreenOpenCondition.class, roundTrip(new ScreenOpenCondition("ftbquests:book")));
        assertEquals("ftbquests:book", book.screen());
    }
}
