package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.npc.NpcEntity;
import net.minecraft.resources.ResourceLocation;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

/** What an NPC without a dialog says. An author's dialog often begins as a copy of it, and has no use for the line once it says something of its own. */
final class PlaceholderLine {
    private PlaceholderLine() {}

    /** The mod's own; a data pack on the server may have another, seen when it is opened. */
    private static DialogGraph placeholder = bundled();

    private static DialogGraph bundled() {
        try (InputStream in = PlaceholderLine.class.getResourceAsStream("/data/npcs_ld/npc_dialogs/" + NpcEntity.PLACEHOLDER_DIALOG.getPath() + ".json")) {
            if (in != null) return DialogManager.fromJson(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            NpcsLd.LOGGER.warn("The placeholder dialog can't be read", e);
        }
        return DialogGraph.builder().build();
    }

    static void opened(ResourceLocation id, DialogGraph graph) {
        if (id.equals(NpcEntity.PLACEHOLDER_DIALOG)) placeholder = graph;
    }

    /** The dialog without the placeholder's lines, as far as nobody changed them or wired anything to them, and without its title. */
    static DialogGraph dropFrom(DialogGraph g) {
        DialogGraph out = g;
        for (GraphNode n : placeholder.nodes().values()) {
            GraphNode here = g.node(n.id());
            if (!(n instanceof DialogNode) || here == null || !same(n, here)) continue;
            if (g.edges().stream().anyMatch(e -> e.fromNode().equals(n.id()) || e.toNode().equals(n.id()))) continue;
            out = out.withoutNode(n.id());
        }
        if (out == g) return g;
        return new DialogGraph(out.title().equals(placeholder.title()) ? Optional.empty() : out.title(),
                out.comment().equals(placeholder.comment()) ? Optional.empty() : out.comment(), List.copyOf(out.nodes().values()), out.edges(), out.entries());
    }

    /** The same but for where they stand. */
    private static boolean same(GraphNode a, GraphNode b) { return json(a).equals(json(b)); }

    private static String json(GraphNode n) {
        return DialogManager.toJson(new DialogGraph(Optional.empty(), Optional.empty(), List.of(n.withPos(NodePos.ZERO)), List.of(), List.of()));
    }
}
