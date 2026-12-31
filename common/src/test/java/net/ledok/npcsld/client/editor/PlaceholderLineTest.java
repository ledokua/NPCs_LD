package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.EntryEdge;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.npcsld.quest.QuestTemplates;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A ready quest put into the dialog of a new NPC: nothing of "I don't have anything to say yet" may be left to be said instead. */
class PlaceholderLineTest {
    private static final ResourceLocation ID = ResourceLocation.parse("world:new");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static String read(String path) throws IOException {
        try (var in = PlaceholderLineTest.class.getResourceAsStream("/data/npcs_ld/" + path)) {
            assertNotNull(in, path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static DialogGraph placeholder() throws IOException { return DialogManager.fromJson(read("npc_dialogs/" + NpcEntity.PLACEHOLDER_DIALOG.getPath() + ".json")); }

    private static DialogGraph ready() throws IOException {
        return Forms.fromJson(QuestTemplates.Template.CODEC, read("quest_templates/1_bring_items.json")).orElseThrow().graph();
    }

    @Test
    void theUntouchedLineGoes() throws IOException {
        EditorModel m = new EditorModel(ID, placeholder());
        m.insert(ready(), 0, 0);
        assertNull(m.root().node("hello"));
        assertEquals(1, m.root().entries().size());
        assertTrue(m.root().title().isEmpty() && m.root().comment().isEmpty(), "nor is it called a placeholder any more");
        m.undo();
        assertNotNull(m.root().node("hello"), "undo brings it back");
    }

    @Test
    void whatAnAuthorMadeOfItStays() throws IOException {
        DialogGraph edited = DialogManager.fromJson(read("npc_dialogs/placeholder.json").replace("Hello!", "Welcome!"));
        EditorModel m = new EditorModel(ID, edited);
        m.insert(ready(), 0, 0);
        assertNotNull(m.root().node("hello"));
        assertEquals(2, m.root().entries().size());
        DialogGraph piece = ready();
        EditorModel noEntry = new EditorModel(ID, placeholder());
        noEntry.insert(new DialogGraph(piece.title(), piece.comment(), java.util.List.copyOf(piece.nodes().values()), piece.edges(), java.util.List.<EntryEdge>of()), 0, 0);
        assertNotNull(noEntry.root().node("hello"), "a piece that starts no conversation takes nothing's place");
    }
}
