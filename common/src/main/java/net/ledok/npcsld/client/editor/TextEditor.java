package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.npcsld.util.ItemPlaceholders;
import net.ledok.npcsld.util.PlaceholderCatalog;
import net.ledok.npcsld.util.Placeholders;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.Dropdown;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;
import net.ledok.vectorlib.client.text.Placeholder;
import net.ledok.vectorlib.client.text.RichTextEditor;
import net.ledok.vectorlib.text.TextSize;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

/**
 * The dialog editor's rich text popup: VectorLib's {@link net.ledok.vectorlib.client.text.TextEditor} (Markdown source,
 * formatting toolbar, live preview) with NPCs_LD's placeholders and previews plugged in.
 * <p>
 * Given a placeholder scope, the toolbar grows a {PH} menu with that scope's placeholders ({@link PlaceholderCatalog};
 * translation keys, key bindings, items and images through their pickers), and the preview shows them resolved the
 * way this player would see them. Headings and sizes are offered only for dialog text, which wraps.
 * <p>
 * Texts a styled dialog or bubble shows (given their node) preview as that real panel, wrapped as in play, in a
 * bigger popup, with a style dropdown and a ▶ preview opening {@link DialogPreviewScreen}.
 */
public final class TextEditor {
    private TextEditor() {}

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
        // Taken now: an item pick swaps in its own screen, and the preview refreshes while that is open.
        Minecraft mc = Minecraft.getInstance();
        @Nullable NpcEntity npc = mc.screen instanceof GraphEditorScreen g ? g.npcEntity() : null;

        var options = net.ledok.vectorlib.client.text.TextEditor.Options.create(title)
                // Sizes only show where text wraps: dialog lines and speech bubbles.
                .sizes(scope == PlaceholderCatalog.Scope.DIALOG)
                .preview(text -> preview(text, scope, npc));
        if (scope != null) {
            options.placeholders(() -> placeholders(scope));
            LangKeys.request();
            // The server's translations land after the popup opens: re-render the preview when they do.
            options.refreshWhen(LangKeys::serverVersion);
        }
        if (styled) options.pane(ctx -> styledPreview(ctx, home, npc));
        net.ledok.vectorlib.client.text.TextEditor.open(canvas, initial, options, onDone);
    }

    /** The scope's catalog entries, with NPCs_LD's pickers for translation keys, key bindings, items and images. */
    private static List<Placeholder> placeholders(PlaceholderCatalog.Scope scope) {
        return PlaceholderCatalog.forScope(scope).stream().map(e -> switch (e.kind()) {
            case TEXT -> Placeholder.of(e.token(), e.label());
            case LANG -> Placeholder.picked(e.token(), e.label(),
                    (canvas, insert) -> LangKeyPicker.open(canvas, key -> insert.accept("{t:" + key + "}")));
            case KEY -> Placeholder.picked(e.token(), e.label(),
                    (canvas, insert) -> SuggestionPicker.open(canvas, "Key binding", List.of("@keys"), name -> insert.accept("{key:" + name + "}")));
            case ITEM -> Placeholder.picked(e.token(), e.label(), (canvas, insert) -> {
                // The picker is a screen of its own; this popup stays on the canvas and is back when it closes.
                Minecraft mc = Minecraft.getInstance();
                mc.setScreen(new ItemPickScreen(mc.screen, id -> insert.accept("{item:" + id + "}"), null,
                        tag -> insert.accept("{item:#" + tag.location() + "}")));
            });
            case IMAGE -> Placeholder.picked(e.token(), e.label(),
                    (canvas, insert) -> TexturePicker.open(canvas, id -> insert.accept("{image:" + id + "}")));
        }).toList();
    }

    /**
     * The styled preview pane: the real panel the text shows in ({@link StyledPreview}) laid out at its style's own
     * width, padding and body scale, then scaled down as a whole to the pane — so it wraps exactly as in play — with
     * the scale shown when shrunk, a style dropdown (preview only; the node keeps its style) and ▶ preview. Rebuilt
     * when the text or the picked style changes, never per frame; revealed at once, so typing never replays the
     * typewriter. A panel taller than the pane scrolls.
     *
     * @return rebuilds the preview from the editor's current text.
     */
    private static Runnable styledPreview(net.ledok.vectorlib.client.text.TextEditor.PaneContext ctx, StyledPreview.Home home,
                                          @Nullable NpcEntity npc) {
        VectorCanvas canvas = ctx.canvas();
        CanvasGroup popup = ctx.popup();
        RichTextEditor editor = ctx.editor();
        float px = ctx.x(), py = ctx.y(), pw = ctx.width(), boxH = ctx.height() - 20;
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
            StyledPreview.Built built = StyledPreview.build(home, editor.component(), styleId[0], npc);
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
            mc.setScreen(new DialogPreviewScreen(mc.screen, home, editor.component(), styleId[0], npc, id -> {
                styleId[0] = id;
                styles.select(id);
                refresh.run();
                canvas.focus(editor.area());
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
}
