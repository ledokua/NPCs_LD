package net.ledok.npcsld.dialog;

import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.action.ActionTypes;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.NodeTypes;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cross-checks {@code docs/FORMAT.md} against the actual registries and codecs, so the hand-authoring
 * reference cannot silently drift from the code: every registered type must be documented, every
 * documented vanilla type must exist, and every codec field key must be mentioned in its type's section
 * (codecs enumerate their own keys via {@link MapCodec#keys}).
 * <p>
 * Only the vanilla {@code npcs_ld:*} types are checked — compat types register solely when their mod is
 * present, which a unit test never sees, so the compat section of the doc stays hand-maintained.
 */
class FormatDocTest {
    private static String doc;
    private static String nodeSection;      // "## 5. Node types" … "## 6."
    private static String conditionSection; // "## 1. Vanilla conditions" … "## 2. Vanilla actions"
    private static String actionSection;    // "## 2. Vanilla actions" … "## 3. Compat"

    @BeforeAll
    static void bootstrap() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
        // Tests run with the module directory as working dir; walk up to be safe.
        Path p = Path.of("").toAbsolutePath();
        while (p != null && !Files.isRegularFile(p.resolve("docs/FORMAT.md"))) p = p.getParent();
        assertTrue(p != null, "docs/FORMAT.md not found above " + Path.of("").toAbsolutePath());
        doc = Files.readString(p.resolve("docs/FORMAT.md"));
        nodeSection = section("## 5. Node types", "## 6.");
        conditionSection = section("## 1. Vanilla conditions", "## 2. Vanilla actions");
        actionSection = section("## 2. Vanilla actions", "## 3. Compat");
    }

    private static String section(String from, String to) {
        int a = doc.indexOf(from), b = doc.indexOf(to, a);
        assertTrue(a >= 0 && b > a, "FORMAT.md is missing the '" + from + "' section");
        return doc.substring(a, b);
    }

    /** The field names a MapCodec reads/writes, straight from the codec itself. */
    private static Set<String> keysOf(MapCodec<?> codec) {
        return codec.keys(JsonOps.INSTANCE).map(e -> e.getAsString()).collect(Collectors.toSet());
    }

    /** A key counts as documented when it appears in backticks or quotes within {@code text}. */
    private static boolean mentions(String text, String key) {
        return text.contains("`" + key + "`") || text.contains("\"" + key + "\"");
    }

    // ---------------------------------------------------------------- registry → doc (nothing undocumented)

    @Test
    void everyNodeTypeIsDocumented() {
        for (ResourceLocation id : NodeTypes.REGISTRY.entries().keySet()) {
            assertTrue(nodeSection.contains("`" + id + "`"),
                    "node type " + id + " (or its alias) has no section in FORMAT.md");
        }
    }

    @Test
    void everyConditionTypeIsDocumented() {
        for (ResourceLocation id : ConditionTypes.REGISTRY.entries().keySet()) {
            if (!id.getNamespace().equals(NpcsLd.MOD_ID)) continue; // compat: never registered in tests
            assertTrue(conditionSection.contains("`" + id.getPath() + "`"),
                    "condition " + id + " is missing from FORMAT.md's vanilla conditions list");
        }
    }

    @Test
    void everyActionTypeIsDocumented() {
        for (ResourceLocation id : ActionTypes.REGISTRY.entries().keySet()) {
            if (!id.getNamespace().equals(NpcsLd.MOD_ID)) continue;
            assertTrue(actionSection.contains("`" + id.getPath() + "`"),
                    "action " + id + " (or its alias) is missing from FORMAT.md's vanilla actions list");
        }
    }

    // ---------------------------------------------------------------- doc → registry (nothing stale)

    @Test
    void everyDocumentedNodeTypeExists() {
        Matcher m = Pattern.compile("### .*?`(npcs_ld:[a-z0-9_]+)`").matcher(nodeSection);
        int found = 0;
        while (m.find()) {
            found++;
            ResourceLocation id = ResourceLocation.parse(m.group(1));
            assertTrue(NodeTypes.REGISTRY.get(id) != null, "FORMAT.md documents unknown node type " + id);
        }
        assertTrue(found > 10, "node-type headings not found — did FORMAT.md's layout change?");
    }

    @Test
    void everyDocumentedConditionExists() {
        for (String name : bulletNames(conditionSection)) {
            assertTrue(ConditionTypes.REGISTRY.get(NpcsLd.id(name)) != null,
                    "FORMAT.md documents unknown condition npcs_ld:" + name);
        }
    }

    @Test
    void everyDocumentedActionExists() {
        for (String name : bulletNames(actionSection)) {
            assertTrue(ActionTypes.REGISTRY.get(NpcsLd.id(name)) != null,
                    "FORMAT.md documents unknown action npcs_ld:" + name);
        }
    }

    /** The `name` of every "- `name` — …" bullet in a section. */
    private static List<String> bulletNames(String section) {
        Matcher m = Pattern.compile("(?m)^- `([a-z0-9_]+)`").matcher(section);
        List<String> names = new ArrayList<>();
        while (m.find()) names.add(m.group(1));
        assertTrue(names.size() > 5, "type bullets not found — did FORMAT.md's layout change?");
        return names;
    }

    // ---------------------------------------------------------------- codec keys → doc (no missing fields)

    /** Canary: if MapCodec.keys() ever came back empty, the coverage loops below would pass vacuously. */
    @Test
    void codecKeyIntrospectionWorks() {
        var waitFor = NodeTypes.REGISTRY.get(NpcsLd.id("wait_for"));
        Set<String> keys = keysOf(NodeTypes.REGISTRY.codecOf(waitFor));
        assertTrue(keys.contains("timeout_ticks") && keys.contains("conditions"),
                "MapCodec.keys() no longer reports field names — the doc coverage tests are blind: " + keys);
    }

    @Test
    void commonNodeKeysAreDocumented() {
        String common = section("### Common node keys", "## 3.");
        for (String key : keysOf(GraphNode.Common.CODEC)) {
            assertTrue(mentions(common, key), "common node key '" + key + "' missing from FORMAT.md");
        }
        assertTrue(mentions(common, "type"), "the dispatch key 'type' is missing from FORMAT.md");
    }

    @Test
    void everyNodeCodecKeyIsDocumentedInItsSection() {
        Set<String> common = keysOf(GraphNode.Common.CODEC);
        for (var type : NodeTypes.REGISTRY.all()) {
            ResourceLocation id = NodeTypes.REGISTRY.idOf(type);
            // Anchor on the heading line: prose in another section may name the type first.
            Matcher heading = Pattern.compile("(?m)^### .*`" + Pattern.quote(id.toString()) + "`").matcher(nodeSection);
            assertTrue(heading.find(), "FORMAT.md has no '### `" + id + "`' heading");
            String section = typeSection(nodeSection.substring(heading.start()), "### ", "\n### ");
            for (String key : keysOf(NodeTypes.REGISTRY.codecOf(type))) {
                if (common.contains(key)) continue; // documented once, in the common-keys table
                assertTrue(mentions(section, key),
                        "FORMAT.md's " + id + " section does not mention the codec field '" + key + "'");
            }
        }
    }

    @Test
    void everyConditionCodecKeyIsDocumentedInItsBullet() {
        for (var type : ConditionTypes.REGISTRY.all()) {
            ResourceLocation id = ConditionTypes.REGISTRY.idOf(type);
            if (!id.getNamespace().equals(NpcsLd.MOD_ID)) continue;
            String bullet = typeSection(conditionSection, "- `" + id.getPath() + "`", "\n- `");
            for (String key : keysOf(ConditionTypes.REGISTRY.codecOf(type))) {
                assertTrue(mentions(bullet, key),
                        "FORMAT.md's '" + id.getPath() + "' condition bullet does not mention the codec field '" + key + "'");
            }
        }
    }

    @Test
    void everyActionCodecKeyIsDocumentedInItsBullet() {
        for (var type : ActionTypes.REGISTRY.all()) {
            ResourceLocation id = ActionTypes.REGISTRY.idOf(type);
            if (!id.getNamespace().equals(NpcsLd.MOD_ID)) continue;
            String bullet = typeSection(actionSection, "- `" + id.getPath() + "`", "\n- `");
            for (String key : keysOf(ActionTypes.REGISTRY.codecOf(type))) {
                assertTrue(mentions(bullet, key),
                        "FORMAT.md's '" + id.getPath() + "' action bullet does not mention the codec field '" + key + "'");
            }
        }
    }

    /** {@code section} from the first occurrence of {@code marker} to the next {@code delimiter} (or its end). */
    private static String typeSection(String section, String marker, String delimiter) {
        int a = section.indexOf(marker);
        assertTrue(a >= 0, "FORMAT.md has no entry starting '" + marker + "'");
        int b = section.indexOf(delimiter, a + marker.length());
        return b < 0 ? section.substring(a) : section.substring(a, b);
    }
}
