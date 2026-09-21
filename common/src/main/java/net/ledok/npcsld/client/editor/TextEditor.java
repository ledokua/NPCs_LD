package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.util.ItemPlaceholders;
import net.ledok.npcsld.util.MarkdownText;
import net.ledok.npcsld.util.PlaceholderCatalog;
import net.ledok.npcsld.util.Placeholders;
import net.ledok.npcsld.util.TextSize;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.CanvasNode;
import net.ledok.vectorlib.client.canvas.ShapeNode;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.ColorPicker;
import net.ledok.vectorlib.client.canvas.widget.ContextMenu;
import net.ledok.vectorlib.client.canvas.widget.Dropdown;
import net.ledok.npcsld.npc.NpcEntity;
import net.minecraft.resources.ResourceLocation;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;
import net.ledok.vectorlib.client.canvas.widget.Slider;
import net.ledok.vectorlib.client.canvas.widget.TextArea;
import net.ledok.vectorlib.client.canvas.widget.Widget;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * FTB-style rich text editor popup: a Markdown source area ({@link MarkdownText}), a formatting toolbar and a live
 * preview. Ctrl+Enter or ✔ applies.
 * <p>
 * The toolbar toggles bold, italic, underline, strikethrough and obfuscated on the selection, colors it through a
 * {@link ColorPicker} (the 16 vanilla chat colors as presets), and — for text that wraps (dialog lines, bubbles) —
 * makes lines headings or wraps the selection in a {@code {size:}} span. Its edits live in {@link MarkdownEditing}.
 * <p>
 * Given a placeholder scope, the toolbar grows a {PH} menu inserting that scope's placeholders (items and key
 * bindings through their pickers), and the preview shows them resolved the way this player would see them.
 * <p>
 * Texts a styled dialog or bubble shows (given their node) preview as that real panel, wrapped as in play, in a
 * bigger popup, with a style dropdown and a ▶ preview opening {@link DialogPreviewScreen}.
 */
public final class TextEditor {
    private TextEditor() {}

    /** The color a picker starts at when nothing is picked yet and the selection has none: vanilla gold. */
    private static final int DEFAULT_COLOR = 0xFFAA00;

    /** Text without placeholders (an NPC's name): no {PH} menu, the preview shows the text as written. */
    public static void open(VectorCanvas canvas, String title, Component initial, Consumer<Component> onDone) {
        open(canvas, title, initial, null, onDone);
    }

    public static void open(VectorCanvas canvas, String title, Component initial,
                            @Nullable PlaceholderCatalog.Scope scope, Consumer<Component> onDone) {
        open(canvas, title, initial, scope, null, onDone);
    }

    /**
     * @param home the node the text belongs to when a styled dialog or bubble shows it (dialog lines, options, bubbles):
     *             the preview is then that real panel, with a style dropdown and a ▶ preview over the world. Message
     *             texts and texts without a node keep the plain preview.
     */
    public static void open(VectorCanvas canvas, String title, Component initial, @Nullable PlaceholderCatalog.Scope scope,
                            @Nullable StyledPreview.Home home, Consumer<Component> onDone) {
        boolean styled = home != null && scope != null && scope != PlaceholderCatalog.Scope.MESSAGE;
        // Sizes only show where text wraps: dialog lines and speech bubbles.
        boolean sizes = scope == PlaceholderCatalog.Scope.DIALOG;
        float sw = canvas.width(), sh = canvas.height();
        // A styled preview is the panel at its real width, scaled down to fit: give it the room the screen has.
        float w = styled ? Math.min(900, sw - 16) : Math.min(480, sw - 40);
        float h = styled ? Math.min(560, sh - 16) : Math.min(320, sh - 40);
        float x0 = (sw - w) / 2, y0 = (sh - h) / 2;
        CanvasGroup popup = new CanvasGroup();
        popup.at(x0, y0);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of(title).at(8, 7).color(0xFF7DF9FF).shadow(true));

        float previewH = 56;
        float areaY = 42;
        // Styled: source and preview side by side when the source column keeps the toolbar's width and the preview
        // still gets a real column; stacked (source above) on narrow screens.
        boolean sideBySide = styled && w >= 660;
        float areaW = w - 16, areaH = h - areaY - previewH - 30;
        float previewX = 8, previewY = 0, previewW = w - 16;
        if (sideBySide) {
            areaW = Math.max(350, (w - 24) * 0.42f);
            areaH = h - areaY - 30;
            previewX = 16 + areaW;
            previewY = areaY;
            previewW = w - 24 - areaW;
        } else if (styled) {
            areaH = Math.max(40, (h - areaY - 30 - 20) * 0.38f);
            previewY = areaY + areaH + 4;
        }
        String initialSource = MarkdownText.serialize(initial).orElseGet(() -> MarkdownText.escape(initial.getString()));
        SourceArea area = new SourceArea(areaW, areaH, initialSource);
        area.hint(hint(scope != null, sizes));
        popup.add(area).at(8, areaY);

        // Taken now: an item pick swaps in its own screen, and the preview refreshes while that is open.
        Minecraft mc = Minecraft.getInstance();
        @Nullable NpcEntity npc = mc.screen instanceof GraphEditorScreen g ? g.npcEntity() : null;

        Runnable refreshPreview;
        if (styled) {
            refreshPreview = styledPreview(canvas, popup, area, home, npc, previewX, previewY, previewW, h - 30 - (previewY + 20));
        } else {
            Function<String, Component> shown = s -> preview(MarkdownText.parse(s), scope, npc);
            popup.add(TextNode.of("preview").at(8, areaY + areaH + 6).color(0xFFB0B0B0).scale(0.8f));
            TextNode preview = TextNode.of(shown.apply(area.text())).maxWidth((int) (w - 24)).shadow(true);
            CanvasGroup previewBox = new CanvasGroup();
            previewBox.add(Shapes.rect(0, 0, w - 16, previewH - 12).fill(0xFF1A1D22));
            previewBox.add(new ScrollPanel(w - 16, previewH - 12, preview.at(4, 3)));
            popup.add(previewBox).at(8, areaY + areaH + 16);
            refreshPreview = () -> preview.text(shown.apply(area.text()));
        }
        area.onChange(s -> refreshPreview.run());
        if (scope != null) {
            LangKeys.request();
            // The server's translations land after the popup opens: re-render the preview when they do.
            Widget langWatch = new Widget(0, 0) {
                @Override protected void rebuild() { refreshPreview.run(); }
            };
            langWatch.bind(LangKeys::serverVersion);
            langWatch.pickable(false);
            popup.add(langWatch);
        }

        // Done without an edit keeps a component Markdown can't express as it was, not its flattened text.
        Runnable done = () -> {
            canvas.closePopups();
            onDone.accept(area.text().equals(initialSource) ? initial : MarkdownText.parse(area.text()));
        };
        area.onSubmit(done);

        // Toolbar: every tool reads the selection the area had when the tool was pressed, puts the edited text back
        // with the selection on the edited text, and hands focus back to the area.
        Runnable refocus = () -> area.restore(canvas);
        Consumer<MarkdownEditing.@Nullable Edit> put = edit -> {
            if (edit == null) { refocus.run(); return; }
            if (!edit.text().equals(area.text())) {
                area.text(edit.text());
                refreshPreview.run();
            }
            area.select(edit.selStart(), edit.selEnd());
            canvas.focus(area);
        };
        float bx = 8, by = 20;
        bx = emphasisTool(popup, bx, by, area, put, MarkdownText.Flag.BOLD, Component.literal("B").withStyle(ChatFormatting.BOLD), "Bold — **text**");
        bx = emphasisTool(popup, bx, by, area, put, MarkdownText.Flag.ITALIC, Component.literal("I").withStyle(ChatFormatting.ITALIC), "Italic — *text*");
        bx = emphasisTool(popup, bx, by, area, put, MarkdownText.Flag.UNDERLINE, Component.literal("U").withStyle(ChatFormatting.UNDERLINE), "Underline — __text__");
        bx = emphasisTool(popup, bx, by, area, put, MarkdownText.Flag.STRIKETHROUGH, Component.literal("S").withStyle(ChatFormatting.STRIKETHROUGH), "Strikethrough — ~~text~~");
        bx = emphasisTool(popup, bx, by, area, put, MarkdownText.Flag.OBFUSCATED, Component.literal("▒"), "Obfuscated (shifting letters) — ||text||");
        bx += 4;

        Button colorButton = new Button(22, 16, Component.empty(), null);
        ShapeNode swatch = Shapes.rect(0, 0, 10, 8).fill(0xFF000000 | lastColor()).stroke(Stroke.of(0xFF000000, 1));
        swatch.pickable(false);
        float colorX = bx;
        colorButton.onClick(() -> {
            int[] sel = area.selection();
            String text = area.text();
            int initialRgb = MarkdownEditing.colorAt(text, sel[0], sel[1]).orElse(lastColor());
            ColorPicker picker = ColorPicker.open(canvas, x0 + colorX, y0 + by + 17, colorButton, initialRgb);
            if (picker.canvas() != canvas) { refocus.run(); return; } // a second click closed an open picker
            picker.presets(VANILLA_COLORS)
                    .onPick(rgb -> {
                        swatch.fill(0xFF000000 | rgb);
                        put.accept(MarkdownEditing.color(text, sel[0], sel[1], rgb));
                    })
                    .onCancel(refocus)
                    .onClear(() -> put.accept(MarkdownEditing.uncolor(text, sel[0], sel[1])));
        });
        colorButton.tooltip(Component.literal("Color — {#ff8800}text{/}"));
        popup.add(colorButton).at(bx, by);
        popup.add(swatch).at(bx + 6, by + 4);
        bx += 24;

        if (sizes) {
            Button size = Button.of(30, "Aa ▾", null);
            size.size(30, 16);
            float sizeX = bx;
            size.onClick(() -> sizeMenu(canvas, area, put, x0 + sizeX, y0 + by + 17, size));
            size.tooltip(Component.literal("Headings and text size"));
            popup.add(size).at(bx, by);
            bx += 32;
        }
        if (scope != null) {
            bx += 4;
            Button ph = Button.of(30, "§b{PH}", null);
            float menuX = x0 + bx, menuY = y0 + by + 17;
            ph.onClick(() -> placeholderMenu(canvas, area, scope, menuX, menuY, ph));
            ph.size(30, 16);
            ph.tooltip(Component.literal("Insert a placeholder"));
            popup.add(ph).at(bx, by);
        }

        popup.add(Button.of(40, "§a✔ Done", done).size(40, 16)).at(w - 90, h - 22);
        popup.add(Button.of(40, "Cancel", canvas::closePopups).size(40, 16)).at(w - 46, h - 22);
        popup.add(Button.of(16, "✕", canvas::closePopups).size(16, 16)).at(w - 22, 5);
        popup.add(TextNode.of("Ctrl+Enter applies · Esc cancels").at(8, h - 17).color(0xFF808080).scale(0.75f));

        canvas.showPopup(null, popup);
        canvas.focus(area);
    }

    /** The source area's hint: the Markdown it takes; headings and sizes only where they show, {PH} only with placeholders. */
    static String hint(boolean placeholders, boolean sizes) {
        StringBuilder s = new StringBuilder("Markdown: **bold** *italic* __underline__ ~~strike~~ ||obfuscated|| · {#ff8800}color{/}");
        if (sizes) s.append(" · # heading · {size:1.5}size{/}");
        s.append(" · \\* for a literal *");
        if (placeholders) s.append(" · {PH} inserts placeholders");
        return s.append(" · Enter = new line").toString();
    }

    /** The 16 vanilla chat colors, in their enum order: the color picker's presets. */
    private static final List<Integer> VANILLA_COLORS = vanillaColors();

    private static List<Integer> vanillaColors() {
        List<Integer> out = new ArrayList<>();
        for (ChatFormatting f : ChatFormatting.values()) if (f.isColor() && f.getColor() != null) out.add(f.getColor());
        return List.copyOf(out);
    }

    /** The color picked last in any picker, else gold. */
    private static int lastColor() {
        List<Integer> recent = ColorPicker.recent();
        return recent.isEmpty() ? DEFAULT_COLOR : recent.get(0);
    }

    private static float emphasisTool(CanvasGroup popup, float x, float y, SourceArea area, Consumer<MarkdownEditing.@Nullable Edit> put,
                                      MarkdownText.Flag flag, Component label, String tooltip) {
        Button b = new Button(18, 16, label, () -> {
            int[] sel = area.selection();
            put.accept(MarkdownEditing.toggle(area.text(), sel[0], sel[1], flag));
        });
        b.tooltip(Component.literal(tooltip));
        popup.add(b).at(x, y);
        return x + 20;
    }

    /** Headings for the lines the selection touches, a size span around it, or plain text again. */
    private static void sizeMenu(VectorCanvas canvas, SourceArea area, Consumer<MarkdownEditing.@Nullable Edit> put,
                                 float x, float y, CanvasNode owner) {
        int[] sel = area.selection();
        String text = area.text();
        ContextMenu menu = ContextMenu.create();
        for (TextSize.Heading kind : TextSize.Heading.values()) {
            String name = switch (kind) {
                case H1 -> "Heading 1";
                case H2 -> "Heading 2";
                case H3 -> "Heading 3";
                case SUB -> "Subtext";
            };
            menu.item(new ContextMenu.Item(Component.literal(name), () -> put.accept(MarkdownEditing.heading(text, sel[0], sel[1], kind)),
                    true, Component.literal(kind.marker() + "  ×" + TextSize.canonicalValue(Float.toString(kind.scale())))));
        }
        menu.item(new ContextMenu.Item(Component.literal("Normal text"), () -> put.accept(MarkdownEditing.heading(text, sel[0], sel[1], null)),
                true, null));
        menu.item(new ContextMenu.Item(Component.literal("Size…"), () -> sizePopup(canvas, area, put, text, sel, x, y, owner),
                true, Component.literal("{size:}")));
        if (MarkdownEditing.sizeAt(text, sel[0], sel[1]).isPresent()) {
            menu.item(new ContextMenu.Item(Component.literal("Remove size"), () -> put.accept(MarkdownEditing.unsize(text, sel[0], sel[1])),
                    true, null));
        }
        menu.open(canvas, x, y, owner);
    }

    /** A slider from 0.5 to 4 in quarter steps; Apply wraps the selection in (or retargets) a size span. */
    private static void sizePopup(VectorCanvas canvas, SourceArea area, Consumer<MarkdownEditing.@Nullable Edit> put,
                                  String text, int[] sel, float x, float y, CanvasNode owner) {
        double initial = MarkdownEditing.sizeAt(text, sel[0], sel[1]).orElse(1.5);
        float w = 140, h = 62;
        SizeBox box = new SizeBox(() -> area.restore(canvas));
        box.add(canvas.theme().widgets().popup().create(0, 0, w, h));
        box.add(TextNode.of("Text size").at(6, 6).color(0xFFB0B0B0).scale(0.8f));
        TextNode value = TextNode.of(times(initial)).at(w - 6, 5).align(TextNode.Align.RIGHT).color(0xFFFFFFFF);
        box.add(value);
        Slider slider = new Slider(w - 12, TextSize.MIN, TextSize.MAX, 0.25, initial, v -> value.text(times(v)));
        slider.formatter(v -> Component.empty());
        box.add(slider).at(6, 18);
        box.add(Button.of(62, "Apply", () -> {
            double v = slider.value();
            canvas.closeTopPopup();
            put.accept(MarkdownEditing.size(text, sel[0], sel[1], v));
        }).size(62, 16)).at(6, h - 22);
        box.add(Button.of(62, "Cancel", canvas::closeTopPopup).size(62, 16)).at(w - 68, h - 22);
        box.at(Math.max(0, Math.min(x, canvas.width() - w)), Math.max(0, Math.min(y, canvas.height() - h)));
        canvas.pushPopup(owner, box);
        if (box.canvas() == canvas) canvas.focus(slider);
    }

    private static String times(double v) {
        return "×" + TextSize.canonicalValue(Double.toString(v));
    }

    /** The size popup: hands focus back to the source area however it closes. */
    private static final class SizeBox extends CanvasGroup implements VectorCanvas.PopupListener {
        private final Runnable onClosed;

        SizeBox(Runnable onClosed) { this.onClosed = onClosed; }

        @Override
        public void popupClosed() { onClosed.run(); }
    }

    /**
     * The source area. Pressing a toolbar button moves focus to it, and a text area drops its selection when it loses
     * focus: the selection it had then is kept for the tools.
     */
    private static final class SourceArea extends TextArea {
        private int keptStart, keptEnd;

        SourceArea(float width, float height, String text) {
            super(width, height, text, null);
        }

        @Override
        public void onFocusChanged(boolean focused) {
            if (!focused) {
                keptStart = selectionStart();
                keptEnd = selectionEnd();
            }
            super.onFocusChanged(focused);
        }

        /** Focus the area again with the selection it had when focus left it (a tool closed without editing). */
        void restore(VectorCanvas canvas) {
            if (!focused) {
                int n = text().length();
                select(Math.min(keptStart, n), Math.min(keptEnd, n));
            }
            canvas.focus(this);
        }

        /** The selection now, or the one kept when focus last left the area. */
        int[] selection() {
            if (focused) return new int[] { selectionStart(), selectionEnd() };
            int n = text().length();
            return new int[] { Math.min(keptStart, n), Math.min(keptEnd, n) };
        }
    }

    /**
     * The styled preview pane: the real panel the text shows in ({@link StyledPreview}) laid out at its style's own
     * width, padding and body scale, then scaled down as a whole to the pane — so it wraps exactly as in play — with
     * the scale shown when shrunk, a style dropdown (preview only; the node keeps its style) and ▶ preview. Rebuilt
     * when the text or the picked style changes, never per frame; revealed at once, so typing never replays the
     * typewriter. A panel taller than the pane scrolls.
     *
     * @return rebuilds the preview from the area's current text.
     */
    private static Runnable styledPreview(VectorCanvas canvas, CanvasGroup popup, TextArea area, StyledPreview.Home home,
                                          @Nullable NpcEntity npc, float px, float py, float pw, float boxH) {
        ResourceLocation[] styleId = { StyledPreview.defaultStyle(home, npc) };
        popup.add(TextNode.of(home.kind() == StyledPreview.Kind.BUBBLE ? "bubble preview" : "preview")
                .at(px, py + 5).color(0xFFB0B0B0).scale(0.8f));
        TextNode scaleLabel = TextNode.of("").color(0xFF808080).scale(0.75f);
        popup.add(scaleLabel.at(px + (home.kind() == StyledPreview.Kind.BUBBLE ? 58 : 32), py + 6));

        StyledPreview.Host host = new StyledPreview.Host();
        ScrollPanel scroll = new ScrollPanel(pw, boxH, host);
        CanvasGroup box = new CanvasGroup();
        box.add(Shapes.rect(0, 0, pw, boxH).fill(0xFF1A1D22));
        box.add(scroll);
        popup.add(box).at(px, py + 20);
        float inner = scroll.innerWidth();
        Runnable refresh = () -> {
            StyledPreview.Built built = StyledPreview.build(home, MarkdownText.parse(area.text()), styleId[0], npc);
            if (built.dialog() != null) built.dialog().revealAll();
            float fit = Math.min(1, (inner - 2 * StyledPreview.Host.MARGIN) / Math.max(1, built.canvas().width()));
            host.show(built, fit);
            host.at(Math.max(0, (inner - host.width()) / 2), 0);
            scaleLabel.text(fit < 0.995f ? Math.round(fit * 100) + "%" : "");
        };
        refresh.run();

        float playW = 62;
        float ddW = Math.max(60, Math.min(170, pw - playW - 4 - 90));
        Dropdown<ResourceLocation> styles = new Dropdown<>(ddW, StyledPreview.styleIds(), styleId[0],
                id -> Component.literal(id.toString()), id -> { styleId[0] = id; refresh.run(); });
        styles.searchable(true);
        styles.size(ddW, 16);
        styles.tooltip(Component.literal("Preview another style — the node keeps its own"));
        popup.add(styles).at(px + pw - playW - 4 - ddW, py);
        Button play = Button.of(playW, "▶ preview", () -> {
            Minecraft mc = Minecraft.getInstance();
            // A screen of its own over the world; this popup stays on the editor canvas and is back when it closes.
            mc.setScreen(new DialogPreviewScreen(mc.screen, home, MarkdownText.parse(area.text()), styleId[0], npc, id -> {
                styleId[0] = id;
                styles.select(id);
                refresh.run();
                canvas.focus(area);
            }));
        });
        play.size(playW, 16);
        play.tooltip(Component.literal("Show it as the real dialog, at its true size and place"));
        popup.add(play).at(px + pw - playW, py);
        return refresh;
    }

    /** The text as it will look where it is used, resolved for this client's player. */
    private static Component preview(Component text, @Nullable PlaceholderCatalog.Scope scope, @Nullable Entity npc) {
        if (scope == null) return TextSize.strip(text); // names: drawn by vanilla, at normal size
        var player = Minecraft.getInstance().player;
        if (player != null) text = Placeholders.preview(text, player, npc, LangKeys::serverText);
        return scope == PlaceholderCatalog.Scope.MESSAGE
                ? TextSize.strip(ItemPlaceholders.toChat(net.ledok.npcsld.client.dialog.ClientLangText.resolve(text)))
                : net.ledok.npcsld.client.watch.ClientKeyText.apply(text, scope == PlaceholderCatalog.Scope.DIALOG,
                        net.ledok.npcsld.client.dialog.InlineIcons.DEFAULT_ITEM_LIGHT, net.ledok.npcsld.client.dialog.InlineIcons.NpcFace.of(npc));
    }

    private static void placeholderMenu(VectorCanvas canvas, TextArea area, PlaceholderCatalog.Scope scope,
                                        float x, float y, CanvasNode owner) {
        ContextMenu menu = ContextMenu.create();
        for (PlaceholderCatalog.Entry e : PlaceholderCatalog.forScope(scope)) {
            menu.item(new ContextMenu.Item(Component.literal(e.token().replace(":}", ":…}")).withStyle(ChatFormatting.AQUA),
                    () -> insertPlaceholder(canvas, area, e), true, Component.literal(e.label())));
        }
        menu.open(canvas, x, y, owner);
    }

    private static void insertPlaceholder(VectorCanvas canvas, TextArea area, PlaceholderCatalog.Entry e) {
        switch (e.kind()) {
            case TEXT -> insert(canvas, area, e.token());
            case LANG -> LangKeyPicker.open(canvas, key -> insert(canvas, area, "{t:" + key + "}"));
            case KEY -> SuggestionPicker.open(canvas, "Key binding", List.of("@keys"),
                    name -> insert(canvas, area, "{key:" + name + "}"));
            case ITEM -> {
                // The picker is a screen of its own; this popup stays on the canvas and is back when it closes.
                Minecraft mc = Minecraft.getInstance();
                mc.setScreen(new ItemPickScreen(mc.screen, id -> insert(canvas, area, "{item:" + id + "}"), null,
                        tag -> insert(canvas, area, "{item:#" + tag.location() + "}")));
            }
            case IMAGE -> TexturePicker.open(canvas, id -> insert(canvas, area, "{image:" + id + "}"));
        }
    }

    private static void insert(VectorCanvas canvas, TextArea area, String s) {
        area.insert(s);
        canvas.focus(area);
    }
}
