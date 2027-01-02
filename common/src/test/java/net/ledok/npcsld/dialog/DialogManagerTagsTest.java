package net.ledok.npcsld.dialog;

import com.google.gson.JsonParser;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.profiling.InactiveProfiler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** When dialogs are judged against item tags, and whose problems a dialog id shows after local overrides come and go. */
class DialogManagerTagsTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static String json(String text) {
        return DialogManager.toJson(DialogGraph.builder().node(DialogNode.of("a", Component.literal(text))).entry("a").build());
    }

    private static boolean mentions(ResourceLocation id, String part) {
        return DialogManager.get().problems(id).stream().anyMatch(p -> p.message().contains(part));
    }

    @Test
    void tagsAreJudgedOnceLoadedAndLocalOverridesOnlyWhileTheyParse(@TempDir Path world) throws Exception {
        DialogManager dm = DialogManager.get();
        ResourceLocation intro = ResourceLocation.fromNamespaceAndPath("world", "intro");
        Path dialogs = world.resolve("dialogs");
        try {
            dm.setLocalPaths(null, world);
            dm.apply(Map.of(intro, JsonParser.parseString(json("Chop {item:#minecraft:nope}"))), net.minecraft.server.packs.resources.ResourceManager.Empty.INSTANCE, InactiveProfiler.INSTANCE);
            assertFalse(mentions(intro, "item tag"), "a datapack load runs before its tags are bound: tags are not judged yet");

            dm.onTagsLoaded();
            assertTrue(mentions(intro, "no item tag"), "once the tags are in, the dialog is checked with them");

            Files.createDirectories(dialogs);
            Files.writeString(dialogs.resolve("intro.json"), json("Take {item:minecraft:diamnd}"));
            dm.reloadLocal();
            assertTrue(mentions(intro, "minecraft:diamnd"), "the local override brings its own problems");
            assertFalse(mentions(intro, "item tag"));

            Files.writeString(dialogs.resolve("intro.json"), "{ this is not a dialog");
            dm.reloadLocal();
            assertTrue(mentions(intro, "no item tag"), "a broken override leaves the datapack dialog, with its problems");
            assertFalse(mentions(intro, "minecraft:diamnd"));

            Files.writeString(dialogs.resolve("intro.json"), json("All fine"));
            dm.reloadLocal();
            assertTrue(dm.problems(intro).isEmpty(), "a clean override has none");
            Files.delete(dialogs.resolve("intro.json"));
            dm.reloadLocal();
            assertTrue(mentions(intro, "no item tag"), "a deleted override brings the datapack dialog's problems back");

            // Outside a datapack reload the bound tags are current, even if the last reload never finished.
            dm.apply(Map.of(), net.minecraft.server.packs.resources.ResourceManager.Empty.INSTANCE, InactiveProfiler.INSTANCE);
            ResourceLocation quest = ResourceLocation.fromNamespaceAndPath("world", "quest");
            Files.writeString(dialogs.resolve("quest.json"), json("Chop {item:#minecraft:nope}"));
            dm.reloadLocal();
            assertTrue(mentions(quest, "no item tag"), "a local rescan judges tags right away");
        } finally {
            dm.setLocalPaths(null, null);
            dm.apply(Map.of(), net.minecraft.server.packs.resources.ResourceManager.Empty.INSTANCE, InactiveProfiler.INSTANCE);
            dm.onTagsLoaded();
        }
    }
}
