package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.util.LegacyText;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;
import net.ledok.vectorlib.client.canvas.widget.TextArea;
import net.ledok.vectorlib.client.canvas.widget.Widget;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/**
 * FTB-style rich text editor popup: a source area using {@code &} codes, a formatting toolbar (bold, italic,
 * underline, strikethrough, obfuscated, 16 colours, reset) and a live preview. Ctrl+Enter or ✔ applies.
 */
public final class TextEditor {
    private TextEditor() {}

    public static void open(VectorCanvas canvas, String title, Component initial, Consumer<Component> onDone) {
        float sw = canvas.width(), sh = canvas.height();
        float w = Math.min(480, sw - 40), h = Math.min(320, sh - 40);
        float x0 = (sw - w) / 2, y0 = (sh - h) / 2;
        CanvasGroup popup = new CanvasGroup();
        popup.at(x0, y0);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of(title).at(8, 7).color(0xFF7DF9FF).shadow(true));

        float previewH = 56;
        float areaY = 42, areaH = h - areaY - previewH - 30;
        TextArea area = new TextArea(w - 16, areaH, LegacyText.toLegacy(initial).orElse(initial.getString()), null);
        area.hint("Type here. &6 colour, &l bold, &o italic, &n underline, &m strike, &r reset. {player} {npc} {t:lang.key} placeholders. Enter = new line.");
        popup.add(area).at(8, areaY);

        popup.add(TextNode.of("preview").at(8, areaY + areaH + 6).color(0xFFB0B0B0).scale(0.8f));
        TextNode preview = TextNode.of(LegacyText.toComponent(area.text())).maxWidth((int) (w - 24)).shadow(true);
        CanvasGroup previewBox = new CanvasGroup();
        previewBox.add(Shapes.rect(0, 0, w - 16, previewH - 12).fill(0xFF1A1D22));
        previewBox.add(new ScrollPanel(w - 16, previewH - 12, preview.at(4, 3)));
        popup.add(previewBox).at(8, areaY + areaH + 16);
        area.onChange(s -> preview.text(LegacyText.toComponent(s)));

        Runnable done = () -> { canvas.closePopups(); onDone.accept(LegacyText.toComponent(area.text())); };
        area.onSubmit(done);

        // Toolbar.
        float bx = 8, by = 20;
        Runnable refocus = () -> canvas.focus(area);
        bx = tool(popup, bx, by, "§lB", () -> { apply(area, "&l"); refocus.run(); });
        bx = tool(popup, bx, by, "§oI", () -> { apply(area, "&o"); refocus.run(); });
        bx = tool(popup, bx, by, "§nU", () -> { apply(area, "&n"); refocus.run(); });
        bx = tool(popup, bx, by, "§mS", () -> { apply(area, "&m"); refocus.run(); });
        bx = tool(popup, bx, by, "§kX", () -> { apply(area, "&k"); refocus.run(); });
        bx += 4;
        for (ChatFormatting f : ChatFormatting.values()) {
            if (!f.isColor() || f.getColor() == null) continue;
            char code = f.getChar();
            Swatch s = new Swatch(0xFF000000 | f.getColor(), () -> { apply(area, "&" + code); refocus.run(); });
            popup.add(s).at(bx, by + 2);
            bx += 11;
        }
        bx += 4;
        bx = tool(popup, bx, by, "§7&r", () -> { area.insert("&r"); refocus.run(); });

        popup.add(Button.of(40, "§a✔ Done", done).size(40, 16)).at(w - 90, h - 22);
        popup.add(Button.of(40, "Cancel", canvas::closePopups).size(40, 16)).at(w - 46, h - 22);
        popup.add(Button.of(16, "✕", canvas::closePopups).size(16, 16)).at(w - 22, 5);
        popup.add(TextNode.of("Ctrl+Enter applies · Esc cancels").at(8, h - 17).color(0xFF808080).scale(0.75f));

        canvas.showPopup(null, popup);
        canvas.focus(area);
    }

    /**
     * Apply a code to the selection: wrap it with the code and, after it, a reset followed by whatever styling was
     * active before the selection, so the rest of the text keeps its look. With no selection just insert the code.
     */
    private static void apply(TextArea area, String code) {
        if (!area.hasSelection()) { area.insert(code); return; }
        String before = activeCodes(area.text().substring(0, area.selectionStart()));
        area.wrapSelection(code, "&r" + before);
    }

    /** The codes that reproduce the style in effect at the end of {@code text}. */
    static String activeCodes(String text) {
        String color = "";
        StringBuilder formats = new StringBuilder();
        for (int i = 0; i + 1 < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '&' && c != '§') continue;
            char k = Character.toLowerCase(text.charAt(i + 1));
            if (k == '#' && i + 8 <= text.length()) { color = "&" + text.substring(i + 1, i + 8); i += 7; continue; }
            ChatFormatting f = ChatFormatting.getByCode(k);
            if (f == null) continue;
            if (f == ChatFormatting.RESET) { color = ""; formats.setLength(0); }
            else if (f.isColor()) color = "&" + k;
            else if (formats.indexOf(String.valueOf(k)) < 0) formats.append(k);
            i++;
        }
        StringBuilder out = new StringBuilder(color);
        for (char k : formats.toString().toCharArray()) out.append('&').append(k);
        return out.toString();
    }

    private static float tool(CanvasGroup popup, float x, float y, String label, Runnable action) {
        popup.add(Button.of(18, label, action).size(18, 16)).at(x, y);
        return x + 20;
    }

    /** A small coloured square that inserts a colour code. */
    private static final class Swatch extends Widget {
        private final int color;
        private final Runnable action;

        Swatch(int color, Runnable action) { super(10, 10); this.color = color; this.action = action; }

        @Override
        protected void rebuild() {
            add(Shapes.rect(0, 0, 10, 10).fill(color).stroke(Stroke.of(hovered ? 0xFFFFFFFF : 0xFF000000, 1)));
        }

        @Override
        public boolean onMouseDown(float x, float y, int button) { if (button == 0) action.run(); return true; }

        @Override
        public Cursor cursor() { return Cursor.HAND; }
    }
}
