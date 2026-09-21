package net.ledok.npcsld.client.editor;

import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.ledok.vectorlib.client.canvas.widget.Toggle;
import net.ledok.vectorlib.client.canvas.widget.VirtualList;
import net.ledok.vectorlib.client.canvas.widget.Widget;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The {@code {t:}} picker: every translation key with its text on the right — the server's npc_lang keys first
 * (gold dot: the text players actually get), then this client's own lang files. The search matches keys and
 * texts; the list is virtual, so tens of thousands of keys cost nothing to show.
 */
final class LangKeyPicker {
    private LangKeyPicker() {}

    static void open(VectorCanvas canvas, Consumer<String> onPick) {
        float w = Math.min(420, canvas.width() - 40);
        float h = Math.min(300, canvas.height() - 40);
        CanvasGroup popup = new CanvasGroup();
        popup.at((canvas.width() - w) / 2, (canvas.height() - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of("Translation key").at(8, 8).color(0xFF7DF9FF).shadow(true));
        popup.add(Button.of(16, "✕", canvas::closeTopPopup).size(16, 16)).at(w - 22, 6);

        VirtualList<LangKeys.Entry> list = new VirtualList<>(w - 16, h - 72, 14, (e, index, rowW) -> {
            Component key = e.server()
                    ? Component.literal("● ").withStyle(ChatFormatting.GOLD).append(Component.literal(e.key()).withStyle(ChatFormatting.WHITE))
                    : Component.literal(e.key());
            // Server texts are Markdown; client lang texts are shown as they are (whether {t:} uses one is unknown, and
            // item names must not be parsed). Both on one line.
            Component text = e.server() ? LangKeys.flatText(e) : Component.literal(e.text().replace('\n', ' '));
            return new Button(rowW, 13, key, () -> { canvas.closeTopPopup(); onPick.accept(e.key()); })
                    .align(TextNode.Align.LEFT).secondary(text);
        });
        list.emptyText(Component.literal("loading translations…"));
        TextNode count = TextNode.of("").align(TextNode.Align.RIGHT).color(0xFFB0B0B0).scale(0.75f);

        State state = new State();
        Runnable[] refill = new Runnable[1];
        TextField search = new TextField(w - 16, "", s -> refill[0].run());
        search.hint("search keys and texts…");
        search.size(w - 16, 16);
        refill[0] = () -> {
            if (state.all == null) return;
            String[] terms = search.text().toLowerCase(Locale.ROOT).trim().split("\\s+");
            List<LangKeys.Entry> shown = new ArrayList<>();
            for (LangKeys.Entry e : state.all) {
                if (state.serverOnly && !e.server()) continue;
                if (matches(e.search(), terms)) shown.add(e);
            }
            list.emptyText(Component.literal(state.all.isEmpty() ? "(no translation keys)" : "(no matches)"));
            list.items(shown);
            list.scrollTo(0);
            count.text(shown.size() + (shown.size() == 1 ? " key" : " keys"));
        };

        popup.add(search).at(8, 24);
        popup.add(list).at(8, 44);
        popup.add(Toggle.of(120, "server keys only", false, v -> { state.serverOnly = v; refill[0].run(); })).at(8, h - 22);
        popup.add(TextNode.of("§6●§7 = the server's npc_lang: what players get").at(136, h - 19).scale(0.75f));
        popup.add(count).at(w - 8, h - 19);
        // Loads the keys on the first frame, and again whenever a newer server table arrives while the picker is
        // open — the text editor's request may land after the author has already clicked through to here.
        Widget loader = new Widget(0, 0) {
            @Override protected void rebuild() {
                LangKeys.entries(entries -> {
                    state.all = entries;
                    refill[0].run();
                });
            }
        };
        loader.bind(LangKeys::serverVersion);
        loader.pickable(false);
        popup.add(loader);
        canvas.pushPopup(null, popup);
        canvas.focus(search);
    }

    private static final class State {
        List<LangKeys.Entry> all;
        boolean serverOnly;
    }

    private static boolean matches(String lowerCandidate, String[] terms) {
        for (String term : terms) if (!term.isEmpty() && !lowerCandidate.contains(term)) return false;
        return true;
    }
}
