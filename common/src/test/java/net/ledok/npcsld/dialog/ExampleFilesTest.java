package net.ledok.npcsld.dialog;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.npc.NpcPreset;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The files under {@code docs/examples/} are documentation people copy, so they are parsed here with the
 * real codecs and run through the real validator. A rename or a schema change breaks this test instead of
 * quietly shipping an example that no longer loads.
 */
class ExampleFilesTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    /** Tests run from the module directory, so walk up to whichever ancestor holds docs/examples. */
    private static Path examples() {
        Path dir = Path.of("").toAbsolutePath();
        for (int up = 0; up < 5 && dir != null; up++, dir = dir.getParent()) {
            Path candidate = dir.resolve("docs/examples");
            if (Files.isDirectory(candidate)) return candidate;
        }
        throw new IllegalStateException("docs/examples not found from " + Path.of("").toAbsolutePath());
    }

    private static JsonElement json(Path file) throws IOException {
        assertTrue(Files.isRegularFile(file), file + " is missing");
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
    }

    @Test
    void exampleDialogLoadsAndValidatesCleanly() throws IOException {
        Path file = examples().resolve("datapack/data/npcs_ld_example/npc_dialogs/guide.json");
        DialogGraph graph = DialogGraph.CODEC.parse(JsonOps.INSTANCE, json(file)).getOrThrow();

        List<GraphValidator.Problem> problems = GraphValidator.validate(graph);
        List<GraphValidator.Problem> errors = problems.stream()
                .filter(p -> p.severity() == GraphValidator.Severity.ERROR).toList();
        assertTrue(errors.isEmpty(), "example dialog has errors: " + errors);
        // Warnings are noise in something people copy, so hold this one to a higher bar than a user graph.
        assertTrue(problems.isEmpty(), "example dialog has warnings: " + problems);
    }

    @Test
    void exampleDialogStillShowsOffTheFeaturesItDocuments() throws IOException {
        Path file = examples().resolve("datapack/data/npcs_ld_example/npc_dialogs/guide.json");
        DialogGraph graph = DialogGraph.CODEC.parse(JsonOps.INSTANCE, json(file)).getOrThrow();

        assertTrue(graph.node("split_gifts") instanceof net.ledok.npcsld.dialog.node.SplitNode);
        assertTrue(graph.node("merge_end") instanceof net.ledok.npcsld.dialog.node.MergeNode);
        assertTrue(graph.node("greet") instanceof net.ledok.npcsld.dialog.node.DialogNode d
                && d.presentation().filter("in_world"::equals).isPresent(), "greet should demo in_world");
        assertTrue(graph.node("narrate") instanceof net.ledok.npcsld.dialog.node.DialogNode n
                && n.autoContinue() > 0, "narrate should demo auto_continue");
        assertFalse(graph.incoming("bubble_idle", net.ledok.npcsld.dialog.node.BubbleNode.VISIBLE).isEmpty(),
                "the idle bubble should demo a gated visible input");
    }

    @Test
    void examplePresetLoads() throws IOException {
        Path file = examples().resolve("datapack/data/npcs_ld_example/npc_presets/guide.json");
        NpcPreset preset = NpcPreset.CODEC.parse(JsonOps.INSTANCE, json(file)).getOrThrow();
        assertTrue(preset.npc().dialog().isPresent(), "the preset should point at its dialog");
    }

    @Test
    void exampleQuestIsCompleteAndClean() throws IOException {
        java.util.Map<net.minecraft.resources.ResourceLocation, DialogGraph> graphs = new java.util.LinkedHashMap<>();
        for (String name : List.of("smith", "mayor")) {
            Path file = examples().resolve("datapack/data/npcs_ld_example/npc_dialogs/" + name + ".json");
            DialogGraph graph = DialogGraph.CODEC.parse(JsonOps.INSTANCE, json(file)).getOrThrow();
            assertTrue(GraphValidator.validate(graph).isEmpty(), name + " has problems: " + GraphValidator.validate(graph));
            graphs.put(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("npcs_ld_example", name), graph);
            Path preset = examples().resolve("datapack/data/npcs_ld_example/npc_presets/" + name + ".json");
            assertTrue(NpcPreset.CODEC.parse(JsonOps.INSTANCE, json(preset)).getOrThrow().npc().reputation().isPresent());
            Path reputation = examples().resolve("datapack/data/npcs_ld_example/npc_reputations/" + name + ".json");
            assertTrue(net.ledok.npcsld.reputation.Reputation.CODEC.parse(JsonOps.INSTANCE, json(reputation)).getOrThrow().ties().get(0).share() < 0);
        }
        var index = net.ledok.npcsld.quest.QuestIndex.build(graphs);
        assertTrue(index.problems().isEmpty(), "the example quest has problems: " + index.problems());
        var quest = index.quest("lost_iron");
        assertTrue(quest.ending("smith") != null && quest.ending("mayor") != null, "both should take the iron");
        assertTrue(quest.ending("mayor").rewards().items().size() == 1, "the journal reads the reward behind the ending");
    }

    /**
     * The compat example uses types registered by the fabric module's compat classes, which are not on this
     * classpath — so it is checked as JSON and for the type ids it exists to demonstrate, not through the codec.
     */
    @Test
    void compatExampleNamesEveryCompatTypeItDemonstrates() throws IOException {
        Path file = examples().resolve("compat/data/npcs_ld_example_compat/npc_dialogs/mentor.json");
        String text = Files.readString(file, StandardCharsets.UTF_8);
        json(file); // valid JSON
        for (String id : List.of("spell_engine:has_spell", "spell_engine:set_spell", "puffish_skills:points",
                "puffish_skills:give", "puffish_skills:category", "ftbquests:quest", "ftbquests:complete", "ftbquests:open_book")) {
            assertTrue(text.contains("\"" + id + "\""), "compat example should use " + id);
        }
        json(examples().resolve("compat/data/npcs_ld_example_compat/npc_presets/mentor.json"));
        json(examples().resolve("compat/pack.mcmeta"));
    }

    @Test
    void examplePackMetaFilesArePresent() throws IOException {
        json(examples().resolve("datapack/pack.mcmeta"));
        json(examples().resolve("resourcepack/pack.mcmeta"));
    }

    @Test
    void exampleStyleLoadsIncludingItsBubbleSection() throws IOException {
        Path file = examples().resolve("resourcepack/assets/npcs_ld_example/npc_styles/slate.json");
        var style = net.ledok.npcsld.client.dialog.DialogStyle.CODEC.parse(JsonOps.INSTANCE, json(file)).getOrThrow();
        assertTrue(style.bubble().maxWidth() > 0, "the example should set a bubble section");
        assertTrue(style.placement().mode()
                == net.ledok.npcsld.client.dialog.DialogStyle.PlacementMode.WORLD_ANCHORED);
        // The example is what people copy, so it has to demonstrate every nine-slice slot, not just the panel.
        assertTrue(style.options().normal().isPresent(), "option button texture");
        assertTrue(style.options().hover().isPresent(), "option hover texture");
        assertTrue(style.options().disabled().isPresent(), "option disabled texture");
        assertTrue(style.name().background().isPresent(), "speaker name tab");
    }
}
