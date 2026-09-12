package net.ledok.npcsld.client.editor;

import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;

import java.util.List;

/** The editor's key reference overlay: sections of (key, action) rows, scrollable. */
public final class KeyReference {
    private record Row(String key, String action) {}
    private record Section(String title, List<Row> rows) {}

    private static final List<Section> SECTIONS = List.of(
            new Section("Canvas", List.of(
                    new Row("Middle Mouse: Drag", "Pan"),
                    new Row("Mouse Wheel", "Zoom in / out (about the cursor)"),
                    new Row("Right Mouse", "Add node here / reset view"),
                    new Row("Left Mouse: Drag", "Select nodes in a box"),
                    new Row("Shift + Left Mouse", "Add to / remove from selection"),
                    new Row("Ctrl + A", "Select all"),
                    new Row("Escape", "Cancel wire · close popup · leave group · close editor"))),
            new Section("Nodes", List.of(
                    new Row("Left Mouse", "Select · drag to move (the whole selection moves)"),
                    new Row("Double-click node", "Open its editor panel (a Group opens its canvas; edit it via its menu)"),
                    new Row("Right Mouse", "Node menu: open, delete, disconnect all"),
                    new Row("Delete / Backspace", "Delete selection"),
                    new Row("Ctrl + C / X / V", "Copy / cut / paste at the cursor — the clipboard carries across dialogs"),
                    new Row("Ctrl + D", "Duplicate selection next to the original"),
                    new Row("Ctrl + Z / Ctrl + Y", "Undo / redo (Ctrl + Shift + Z redoes too)"),
                    new Row("Enter in id field", "Rename node (edges and entries follow)"),
                    new Row("Double-click Group", "Open it (Esc, the ◀ rail arrow or the breadcrumb goes back up)"),
                    new Row("Ctrl + G", "Collapse the selection into a group"),
                    new Row("Side rails (in a group)", "The group's ports: ⊕ adds a pin (drop a wire on it to connect) · double-click edits · Right Mouse reorders / deletes"))),
            new Section("Wires", List.of(
                    new Row("Drag port → port", "Connect (either direction; same kind)"),
                    new Row("Drag port → empty", "Menu: add a connected node"),
                    new Row("Click port", "Start a sticky wire; click a port or empty space to finish"),
                    new Row("Right Mouse (wiring)", "Discard the wire"),
                    new Row("Drag onto a connection", "Disconnect it"),
                    new Row("Right Mouse on port", "Disconnect everything on that port"),
                    new Row("Double-click wire", "Add a reroute point"),
                    new Row("Drag reroute point", "Move it · Right Mouse / double-click removes it"),
                    new Row("Shift + click reroute point", "Add it to the selection (box select works too)"))),
            new Section("File & menu", List.of(
                    new Row("≡ (top right)", "Undo / redo, Save, Save as, Load, Settings, Keys"),
                    new Row("Ctrl + S", "Save (world: / config: only)"),
                    new Row("Ctrl + Shift + S", "Save as…"),
                    new Row("Settings", "Wire style (curves / direct / 2D), snap to grid"),
                    new Row("Double-click Entry box", "List where the conversation may start"),
                    new Row("Click graph name", "Graph settings (title, comment)"))));

    private KeyReference() {}

    public static void open(VectorCanvas canvas, float screenW, float screenH) {
        float w = Math.min(520, screenW - 40), h = Math.min(360, screenH - 60);
        Font font = Minecraft.getInstance().font;
        float keyCol = 0;
        for (Section s : SECTIONS) for (Row r : s.rows()) keyCol = Math.max(keyCol, font.width(r.key()));
        keyCol = Math.min(keyCol + 4, w * 0.45f);
        int descWidth = (int) (w - keyCol - 36);
        CanvasGroup popup = new CanvasGroup();
        popup.at((screenW - w) / 2, (screenH - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of("Key Reference").at(w / 2, 8).align(TextNode.Align.CENTER).color(0xFF7DF9FF).shadow(true));
        popup.add(Button.of(16, "✕", canvas::closePopups).size(16, 16)).at(w - 22, 6);

        CanvasGroup content = new CanvasGroup();
        float y = 0;
        for (Section s : SECTIONS) {
            content.add(TextNode.of("§n" + s.title()).at(keyCol + 8, y).color(0xFFFFE066).shadow(true));
            y += 14;
            for (Row r : s.rows()) {
                TextNode key = TextNode.of(r.key()).at(keyCol, y).align(TextNode.Align.RIGHT).color(0xFFFFFFFF).maxWidth((int) keyCol);
                TextNode desc = TextNode.of(r.action()).at(keyCol + 8, y).color(0xFFC8C8C8).maxWidth(descWidth);
                content.add(key);
                content.add(desc);
                y += Math.max(key.height(font), desc.height(font)) + 2;
            }
            y += 8;
        }
        content.add(Shapes.rect(0, y, 1, 1).fill(0)); // extend bounds to the last row
        ScrollPanel scroll = new ScrollPanel(w - 16, h - 32, content);
        popup.add(scroll).at(8, 26);
        canvas.showPopup(null, popup);
    }
}
