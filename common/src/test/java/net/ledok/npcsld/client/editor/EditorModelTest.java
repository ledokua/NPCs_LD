package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.Edge;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.WaitNode;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Undo over a drag, what counts as saved, and the work an editor leaves behind. */
class EditorModelTest {
    private static final ResourceLocation ID = ResourceLocation.parse("world:test");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static GraphNode wait(String id) { return new WaitNode(GraphNode.Common.of(id), 20); }

    private static EditorModel wired() {
        DialogGraph g = DialogGraph.builder().build().withNode(wait("a")).withNode(wait("b"))
                .withEdge(new Edge("a", "out", "b", "in", List.of(new NodePos(10, 10))));
        return new EditorModel(ID, g);
    }

    private static Edge wire(EditorModel m) { return m.root().edges().get(0); }

    @Test
    void undoPutsADraggedWirePointBack() {
        EditorModel m = wired();
        m.setEdgeLive(wire(m).withPoint(0, new NodePos(20, 20)));
        m.setEdgeLive(wire(m).withPoint(0, new NodePos(30, 30)));
        m.edit(m.graph().withEdge(wire(m).withPoint(0, new NodePos(32, 32))));
        m.undo();
        assertEquals(new NodePos(10, 10), wire(m).points().get(0));
        m.redo();
        assertEquals(new NodePos(32, 32), wire(m).points().get(0));
    }

    @Test
    void aDragIsAStepOfItsOwnAmongTypedEdits() {
        EditorModel m = wired();
        Object typing = new Object();
        m.edit(m.graph().withTitle("t"), typing);
        m.setEdgeLive(wire(m).withPoint(0, new NodePos(20, 20)));
        m.edit(m.graph().withTitle("ti"), typing);
        m.undo();
        assertEquals("t", m.root().title().orElseThrow());
        assertEquals(new NodePos(10, 10), wire(m).points().get(0));
    }

    @Test
    void onlyWhatWasSentIsSaved() {
        EditorModel m = wired();
        m.edit(m.graph().withTitle("sent"));
        DialogGraph sent = m.root();
        m.edit(m.graph().withTitle("typed while it was on its way"));
        m.markSaved(sent);
        assertTrue(m.isDirty());
        m.markSaved(m.root());
        assertFalse(m.isDirty());
    }

    @Test
    void aDraftBelongsToItsServerAndItsDialog() {
        EditorDrafts.Draft draft = EditorDrafts.Draft.of(wired().root(), ID, 7);
        EditorDrafts.keep("server a", ID, draft);
        assertSame(draft, EditorDrafts.get("server a", ID));
        assertNull(EditorDrafts.get("server b", ID));
        assertNull(EditorDrafts.get("server a", ResourceLocation.parse("world:other")));
        assertEquals(7, EditorDrafts.get("server a", ID).savedVersion());

        EditorDrafts.Draft later = EditorDrafts.Draft.of(wired().root().withTitle("later"), ID, 8);
        EditorDrafts.keep("server a", ID, later);
        EditorDrafts.drop(draft);
        assertSame(later, EditorDrafts.get("server a", ID), "dropping the one before doesn't touch it");
        EditorDrafts.drop(later);
        assertNull(EditorDrafts.get("server a", ID));
    }

    @Test
    void aDraftComesBackAsItWas() {
        DialogGraph g = wired().root();
        EditorDrafts.Draft draft = EditorDrafts.Draft.of(g, ID, 1);
        assertNotNull(draft.json());
        assertEquals(DialogManager.toJson(g), DialogManager.toJson(draft.read()));
    }

    @Test
    void aDraftThatCantBeWrittenIsKeptToo() {
        DialogGraph g = DialogGraph.builder().build().withNode(new WaitNode(GraphNode.Common.of("a"), WaitUnit.MAX + 1));
        EditorDrafts.Draft draft = EditorDrafts.Draft.of(g, ID, 1);
        assertNull(draft.json());
        assertSame(g, draft.read());
    }
}
