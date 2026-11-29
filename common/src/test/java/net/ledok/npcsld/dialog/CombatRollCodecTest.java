package net.ledok.npcsld.dialog;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.compat.combatroll.CombatRollCompat.RollCondition;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Codec round-trips for {@code combat_roll:roll}, straight through the record's codec (see SpellEngineBindCodecTest). */
class CombatRollCodecTest {
    private static final Codec<RollCondition> CODEC = RollCondition.CODEC.codec();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    @Test
    void defaultIsOneRollAndEncodesBackToAnEmptyObject() {
        RollCondition c = CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{}")).getOrThrow();
        assertEquals(1, c.amount());
        assertEquals("{}", CODEC.encodeStart(JsonOps.INSTANCE, c).getOrThrow().toString());
    }

    @Test
    void amountSurvivesARoundTripAndZeroIsRejected() {
        RollCondition c = new RollCondition(3);
        assertEquals(c, CODEC.parse(JsonOps.INSTANCE, CODEC.encodeStart(JsonOps.INSTANCE, c).getOrThrow()).getOrThrow());
        assertTrue(CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"amount\":0}")).error().isPresent());
    }
}
