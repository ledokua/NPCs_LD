package net.ledok.npcsld.dialog;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.NpcsLd;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The dialogs shipped inside the jar load with the real codecs and validate cleanly. */
class BundledDialogsTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static DialogGraph load(String name) throws IOException {
        String path = "/data/npcs_ld/npc_dialogs/" + name + ".json";
        try (InputStream in = BundledDialogsTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path + " is missing from resources");
            JsonElement json = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            return DialogGraph.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        }
    }

    @Test
    void bundledDialogsHaveNoErrors() throws IOException {
        for (String name : List.of("placeholder", "example_farmer", "tutorial_pickaxe")) {
            List<GraphValidator.Problem> errors = GraphValidator.validate(load(name)).stream()
                    .filter(p -> p.severity() == GraphValidator.Severity.ERROR).toList();
            assertTrue(errors.isEmpty(), name + " has errors: " + errors);
        }
    }

    @Test
    void tutorialIsWarningFree() throws IOException {
        // People copy the tutorial as their first quest, so it is held to the example-file bar.
        List<GraphValidator.Problem> problems = GraphValidator.validate(load("tutorial_pickaxe"));
        assertTrue(problems.isEmpty(), "tutorial_pickaxe has problems: " + problems);
    }
}
