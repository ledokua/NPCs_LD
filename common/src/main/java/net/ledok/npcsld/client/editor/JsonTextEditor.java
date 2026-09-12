package net.ledok.npcsld.client.editor;

import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.TextArea;

import java.util.function.Consumer;

/** A big multi-line editor for JSON-ish field values (the small inline fields get a ✎ opening this). */
public final class JsonTextEditor {
    private JsonTextEditor() {}

    public static void open(VectorCanvas canvas, String title, String text, Consumer<String> onApply) {
        float w = Math.min(360, canvas.width() - 40);
        float h = Math.min(220, canvas.height() - 40);
        CanvasGroup popup = new CanvasGroup();
        popup.at((canvas.width() - w) / 2, (canvas.height() - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of(title).at(8, 8).color(0xFF7DF9FF).shadow(true));
        popup.add(Button.of(16, "✕", canvas::closeTopPopup).size(16, 16)).at(w - 22, 6);
        TextArea area = new TextArea(w - 16, h - 52, text, null);
        popup.add(area).at(8, 24);
        popup.add(Button.of(80, "✔ Apply", () -> {
            onApply.accept(area.text());
            canvas.closeTopPopup();
        }).size(80, 16)).at(w - 172, h - 22);
        popup.add(Button.of(80, "Cancel", canvas::closeTopPopup).size(80, 16)).at(w - 88, h - 22);
        canvas.pushPopup(null, popup);
        canvas.focus(area);
    }
}
