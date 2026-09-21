package net.ledok.npcsld.dialog;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.compat.spellengine.SpellEngineCompat.BindSpellCondition;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Codec round-trips for {@code spell_engine:bind_spell}. Straight through the record's own codec —
 * registering the compat type in the shared test registry would upset FormatDocTest's registry↔doc
 * cross-check, which expects only vanilla types.
 */
class SpellEngineBindCodecTest {
    private static final Codec<BindSpellCondition> CODEC = BindSpellCondition.CODEC.codec();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    @Test
    void defaultsDecodeFromAnEmptyObjectAndEncodeBackToOne() {
        BindSpellCondition c = CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{}")).getOrThrow();
        assertTrue(c.spells().isEmpty());
        assertEquals("", c.pool());
        assertFalse(c.complete());
        assertEquals(1, c.amount());
        // Byte-stable: nothing but defaults means nothing written.
        assertEquals("{}", CODEC.encodeStart(JsonOps.INSTANCE, c).getOrThrow().toString());
    }

    @Test
    void everyFieldSurvivesARoundTrip() {
        BindSpellCondition c = new BindSpellCondition(
                List.of(ResourceLocation.parse("wizards:fireball"), ResourceLocation.parse("wizards:frost_nova")),
                "wizards:spell_book/arcane", true, 3);
        JsonElement json = CODEC.encodeStart(JsonOps.INSTANCE, c).getOrThrow();
        assertEquals(c, CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
    }
}
