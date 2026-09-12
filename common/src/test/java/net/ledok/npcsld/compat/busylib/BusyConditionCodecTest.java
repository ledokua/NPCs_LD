package net.ledok.npcsld.compat.busylib;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.compat.busylib.BusyLibCompat.BusyCondition;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Codec only — the condition's test() needs a live BusyLib, but its serialized shape must stay stable
 * because it is stored in dialog graph JSON. Deliberately not registered in ConditionTypes here: the
 * registry is JVM-global across tests and the compat only registers when the mod is present.
 */
class BusyConditionCodecTest {
    private static final Codec<BusyCondition> CODEC = BusyCondition.CODEC.codec();

    @Test
    void roundTripsDefaults() {
        var value = new BusyCondition(true, Optional.empty());
        var json = CODEC.encodeStart(JsonOps.INSTANCE, value).getOrThrow();
        assertEquals(value, CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
    }

    @Test
    void parsesExplicitFields() {
        var json = JsonParser.parseString("{\"busy\":false,\"reason\":\"duels_ld:duel\"}");
        assertEquals(new BusyCondition(false, Optional.of("duels_ld:duel")),
                CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
    }

    @Test
    void defaultsOmittedFromJson() {
        var json = CODEC.encodeStart(JsonOps.INSTANCE, new BusyCondition(true, Optional.empty())).getOrThrow();
        assertEquals("{}", json.toString());
    }
}
