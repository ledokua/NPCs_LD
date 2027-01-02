package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.GraphValidator;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.EditorPayloads;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.presentation.CanvasScreen;
import net.ledok.vectorlib.client.presentation.Placement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Full-screen dialog graph editor: canvas, nodes, wires, undo/redo, saving, and a right-hand inspector that
 * appears only while something is selected. Toolbar: File / Edit menus, the graph name (click for settings),
 * Problems, Keys, Close.
 */
public final class GraphEditorScreen extends CanvasScreen {
    private static final float TOOLBAR = 24, INSPECTOR = 220;
    private static @Nullable GraphEditorScreen current;
    private final EditorModel model;
    private final GraphView view;
    private final Inspector inspector;
    private final Button title;
    private final net.ledok.vectorlib.client.canvas.CanvasGroup crumbs = new net.ledok.vectorlib.client.canvas.CanvasGroup();
    private final TextNode status;
    private boolean inspectorShown = true;
    private final int npcEntityId;
    /** Which dialog the work here began from, and what it was like then: somebody else may save it in the meantime. */
    private @Nullable ResourceLocation savedId;
    private int savedVersion;

    public static void open(EditorPayloads.Open payload) {
        DialogGraph graph;
        try {
            graph = DialogManager.fromJson(payload.graphJson());
        } catch (Exception e) {
            unreadable(payload.dialogId(), e);
            return;
        }
        PlaceholderLine.opened(payload.dialogId(), graph);
        GraphEditorScreen screen = new GraphEditorScreen(new EditorModel(payload.dialogId(), graph), payload.npcEntityId());
        screen.savedId = payload.dialogId();
        screen.savedVersion = payload.version();
        screen.offer = true;
        Minecraft.getInstance().setScreen(screen);
    }

    /** An empty editor under the dialog's name would be saved over it: say what is wrong instead. */
    private static void unreadable(ResourceLocation id, Exception e) {
        NpcsLd.LOGGER.error("Can't open dialog {} in the editor", id, e);
        QuestLibrary.takeFocus(id);
        QuestLibrary.takeInsert(id);
        Minecraft mc = Minecraft.getInstance();
        Component text = Component.translatable("npcs_ld.editor.unreadable", id.toString(), reason(e));
        if (mc.screen instanceof GraphEditorScreen g) { g.letGo = false; g.say(false, text); } // the chat is hidden behind these two
        if (mc.screen instanceof QuestStudioScreen q) q.say(false, text);
        if (mc.player != null) mc.player.displayClientMessage(text.copy().withStyle(net.minecraft.ChatFormatting.RED), false);
    }

    /** An exception's message, short enough to be read; a codec's repeats all of the input. */
    static String reason(Exception e) {
        String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return m.length() <= 200 ? m : m.substring(0, 200) + "…";
    }

    public GraphEditorScreen(EditorModel model, int npcEntityId) {
        super(Component.literal("Dialog editor"), VectorCanvas.create(400, 240), Placement.Screen.at(0, 0));
        this.model = model;
        this.npcEntityId = npcEntityId;
        dimBackground(true);

        canvas.add(Shapes.rect(0, 0, 400, TOOLBAR).fill(0xF0181818).id("toolbar_bg"));
        view = canvas.add(new GraphView(model, 400 - INSPECTOR, 240 - TOOLBAR));
        view.at(0, TOOLBAR);
        inspector = canvas.add(new Inspector(model, view, INSPECTOR, 240 - TOOLBAR));
        inspector.at(400 - INSPECTOR, TOOLBAR);
        // Selecting only selects; the editor panel opens on double-click or the node menu's Open,
        // and hides again once the selection moves off the node it was opened for.
        view.onSelectionChanged(() -> {
            if (view.selection().size() != 1 || !view.selection().contains(inspector.shownNode())) inspector.showNothing();
            refreshStatus();
        });
        view.onOpenNode(inspector::showNode);
        view.onEntryClicked(inspector::showEntries);
        inspector.onContentChanged(this::layoutPanels);
        current = this;
        status = canvas.add(TextNode.of("").at(6, 8).color(0xFFB0B0B0).scale(0.8f));

        title = canvas.add(Button.of(100, "", this::graphSettings).align(TextNode.Align.LEFT));
        title.size(100, 16);
        title.id("title");
        canvas.add(crumbs).id("crumbs");
        canvas.add(Button.of(84, "Problems", this::showProblems).size(84, 16)).id("problems");
        canvas.add(Button.of(20, "≡", this::menuPanel).size(20, 16)).id("menu");
        canvas.add(Button.of(20, "✕", this::onClose).size(20, 16)).id("close");
        npcHead = canvas.add(Button.of(18, "", this::toggleNpcMode));
        npcHead.size(18, 18);
        npcFace = canvas.add(net.ledok.vectorlib.client.canvas.ImageNode
                .of(STEVE_SKIN, 0, 0, 14, 14, 64, 64).region(8, 8, 8, 8));
        npcFace.pickable(false);
        npcHat = canvas.add(net.ledok.vectorlib.client.canvas.ImageNode
                .of(STEVE_SKIN, 0, 0, 14, 14, 64, 64).region(40, 8, 8, 8));
        npcHat.pickable(false);
        graphIcon = canvas.add(buildGraphIcon());
        npcPanel = canvas.add(new NpcPanel());
        npcPanel.at(0, TOOLBAR);
        npcPanel.visible(false);
        npcPanel.onChanged(this::refreshNpcHead);
        npcPanel.onOpenPose(this::openPoseEditor);
        npcPanel.onOpenEquipment(() -> setMode(Mode.EQUIP));
        npcPanel.onOpenStyles(() -> {
            var npc = npcEntity();
            Minecraft.getInstance().setScreen(new StyleEditorScreen(this,
                    npc != null ? npc.data().style().orElse(null) : null,
                    () -> setMode(Mode.NPC))); // rebuild the panel so the new style shows in the dropdown
        });
        posePanel = canvas.add(new PosePanel());
        posePanel.at(0, TOOLBAR);
        posePanel.visible(false);
        posePanel.onBack(() -> setMode(Mode.NPC));
        equipPanel = canvas.add(new EquipmentPanel());
        equipPanel.at(0, TOOLBAR);
        equipPanel.visible(false);
        equipPanel.onBack(() -> setMode(Mode.NPC));
        model.onChange(this::refreshStatus);
        QuestLibrary.init();
        QuestLibrary.refresh(); // for the pickers
        focus = QuestLibrary.takeFocus(model.id()).orElse(null);
        insert = QuestLibrary.takeInsert(model.id()).orElse(null);
        refreshStatus();
        layoutPanels();
        model.onChange(() -> letGo = false);
    }

    /** Where to look once the screen has its size. */
    private @Nullable QuestLibrary.Place focus;
    private @Nullable String insert;

    /** Offer the ready quests, to go under what is there already. */
    void insertQuest(String quest) {
        setMode(Mode.GRAPH);
        model.exitTo(0);
        QuestTemplatePopup.insertBelow(canvas(), view, quest);
    }

    ResourceLocation dialogId() { return model.id(); }
    int npcId() { return npcEntityId; }
    boolean unsaved() { return model.isDirty(); }

    /** Open a node's level and show it. */
    void goTo(List<String> path, String node) {
        setMode(Mode.GRAPH);
        model.exitTo(0);
        for (String g : path) model.enter(g);
        if (model.graph().node(node) == null) return;
        view.openNode(node);
        view.focusNode(node);
    }

    void say(boolean ok, Component text) {
        status.text((ok ? "§a" : "§c") + text.getString());
        statusHold = System.currentTimeMillis() + 4000;
    }

    /** The quest nodes of the dialog being edited, saved or not. */
    static List<net.ledok.npcsld.dialog.node.QuestNode> openQuestNodes() {
        return current == null ? List.of() : QuestLibrary.nodes(current.model.root());
    }

    static java.util.Optional<ResourceLocation> openDialog() { return java.util.Optional.ofNullable(current).map(GraphEditorScreen::dialogId); }
    static java.util.Optional<net.ledok.npcsld.npc.NpcEntity> openNpc() { return java.util.Optional.ofNullable(current).map(GraphEditorScreen::npcEntity); }

    private static final float RIGHT_GROUP = 84 + 4 + 20 + 4 + 20 + 4; // Problems, ≡, ✕ and gaps
    private static final ResourceLocation STEVE_SKIN = ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");
    /** Square toolbar button left of Problems: NPC head → NPC panel; graph glyph → back to the graph. */
    private Button npcHead;
    private net.ledok.vectorlib.client.canvas.ImageNode npcFace, npcHat;
    private net.ledok.vectorlib.client.canvas.CanvasGroup graphIcon;
    private NpcPanel npcPanel;
    private PosePanel posePanel;
    private EquipmentPanel equipPanel;
    private boolean npcAttached;
    /** What fills the canvas area: the dialog graph, the NPC editor, the pose editor, or equipment. */
    private enum Mode { GRAPH, NPC, POSE, EQUIP }
    private Mode mode = Mode.GRAPH;

    /** True when the attached NPC renders as a mob (poses then have no visible effect). */
    public boolean npcUsesMobModel() {
        var npc = npcEntity();
        return npc != null && npc.data().mobModel().isPresent();
    }

    @Nullable net.ledok.npcsld.npc.NpcEntity npcEntity() {
        var level = Minecraft.getInstance().level;
        return npcEntityId >= 0 && level != null
                && level.getEntity(npcEntityId) instanceof net.ledok.npcsld.npc.NpcEntity n ? n : null;
    }

    /** Mini node-graph glyph shown on the toolbar button while the NPC panel is open. */
    private static net.ledok.vectorlib.client.canvas.CanvasGroup buildGraphIcon() {
        var g = new net.ledok.vectorlib.client.canvas.CanvasGroup();
        g.pickable(false);
        g.add(net.ledok.vectorlib.client.canvas.ShapeNode.of(net.ledok.vectorlib.client.canvas.Path2D.create()
                .moveTo(5.5f, 4.5f).lineTo(8.5f, 9.5f)).stroke(net.ledok.vectorlib.client.canvas.Stroke.of(0xFFE0E0E0, 1)));
        g.add(Shapes.roundRect(0, 2, 6, 5, 1).fill(0xFF3A86FF));
        g.add(Shapes.roundRect(8, 7, 6, 5, 1).fill(0xFF06D6A0));
        return g;
    }

    /** Toolbar button: from the graph into the NPC editor; from NPC or pose mode back to the graph. */
    private void toggleNpcMode() {
        setMode(mode == Mode.GRAPH ? Mode.NPC : Mode.GRAPH);
    }

    private void openPoseEditor() {
        setMode(Mode.POSE);
    }

    private void setMode(Mode next) {
        if (next != Mode.GRAPH) {
            var npc = npcEntity();
            if (npc == null) { status.text("§cno NPC attached to this editor"); return; }
            switch (next) {
                case NPC -> npcPanel.show(npc);
                case POSE -> posePanel.show(npc);
                case EQUIP -> equipPanel.show(npc);
                default -> {}
            }
        }
        mode = next;
        refreshNpcHead();
        layoutPanels();
        layoutStatus();
    }

    private void refreshNpcHead() {
        var npc = npcEntity();
        npcAttached = npc != null;
        npcHead.visible(npcAttached);
        npcFace.visible(npcAttached && mode == Mode.GRAPH);
        npcHat.visible(npcAttached && mode == Mode.GRAPH);
        graphIcon.visible(npcAttached && mode != Mode.GRAPH);
        if (npc == null) return;
        var skin = net.ledok.npcsld.client.npc.NpcSkins.resolve(npc.data().skin(), npc.data().model());
        npcFace.texture(skin.texture());
        npcHat.texture(skin.texture());
    }

    @Override
    protected void init() {
        super.init();
        current = this; // re-entered from the NPC editor without the constructor running again
        canvas.size(width, height);
        placement = Placement.Screen.at(0, 0);
        if (canvas.find("toolbar_bg") instanceof net.ledok.vectorlib.client.canvas.ShapeNode bg) {
            bg.path(net.ledok.vectorlib.client.canvas.Path2D.create().rect(0, 0, width, TOOLBAR));
        }
        var close = canvas.find("close"); if (close != null) close.at(width - 24, 4);
        var menu = canvas.find("menu"); if (menu != null) menu.at(width - 48, 4);
        var problems = canvas.find("problems"); if (problems != null) problems.at(width - 136, 4);
        refreshNpcHead();
        npcHead.at(4, 3);
        npcFace.at(6, 5);
        npcHat.at(6, 5);
        graphIcon.at(6, 5);
        title.at(titleX(), 4);
        float titleW = Math.max(60, width - RIGHT_GROUP - titleX() - 8);
        title.size(Math.min(titleW, model.path().isEmpty() ? 260 : 140), 16);
        crumbs.at(titleX() + title.width(), 0);
        layoutStatus();
        layoutPanels();
        if (kept != null) { EditorDrafts.drop(kept); kept = null; } // back from the item picker, the style editor…
        letGo = false;
        EditorDrafts.Draft left = offer ? EditorDrafts.get(server, model.id()) : null;
        offer = false;
        if (left != null) offerDraft(left);
        else arrive();
    }

    private void arrive() {
        if (focus != null) {
            QuestLibrary.Place at = focus;
            focus = null;
            goTo(at.path(), at.node());
        }
        if (insert != null) {
            String quest = insert;
            insert = null;
            insertQuest(quest);
        }
    }

    private float titleX() { return npcAttached ? 26 : 4; }

    /** Inside a group the input rail (with its ◀ back arrow) owns the left edge; the status shifts right. */
    private void layoutStatus() {
        if (mode != Mode.GRAPH) { status.at(6, height - 14); return; } // along the bottom, above the panel
        boolean inGroup = !model.path().isEmpty();
        status.at(inGroup ? 4 + RailPinWidget.W + 12 : 6, TOOLBAR + 4);
    }

    /** Show the inspector only while it has something to edit; the canvas takes the rest. */
    private void layoutPanels() {
        if (mode != Mode.GRAPH) { // the NPC / pose / equipment panel replaces the canvas area, toolbar stays
            view.visible(false);
            inspector.visible(false);
            npcPanel.visible(mode == Mode.NPC);
            posePanel.visible(mode == Mode.POSE);
            equipPanel.visible(mode == Mode.EQUIP);
            var panel = switch (mode) { case POSE -> posePanel; case EQUIP -> equipPanel; default -> npcPanel; };
            panel.at(0, TOOLBAR);
            panel.size(width, height - TOOLBAR);
            status.visible(false); // the node/edge counts are graph context; they only clutter these panels
            return;
        }
        npcPanel.visible(false);
        posePanel.visible(false);
        equipPanel.visible(false);
        view.visible(true);
        status.visible(true);
        boolean show = inspector.hasContent();
        inspectorShown = show;
        inspector.visible(show);
        float viewW = show ? width - INSPECTOR : width;
        view.resize(viewW, height - TOOLBAR);
        inspector.size(INSPECTOR, height - TOOLBAR);
        inspector.at(width - INSPECTOR, TOOLBAR);
        status.maxWidth((int) (viewW - 12));
    }

    // ---------------------------------------------------------------- menus

    /** The ≡ panel: undo/redo, file actions and settings. Everything else lives on shortcuts (see Keys). */
    private void menuPanel() {
        float w = 130, h = 8 + 18 * (npcAttached ? 9 : 8);
        var panel = new net.ledok.vectorlib.client.canvas.CanvasGroup();
        panel.at(width - w - 4, TOOLBAR + 2);
        panel.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(net.ledok.vectorlib.client.canvas.Stroke.of(0xFF55606E, 1)));
        float half = (w - 12) / 2;
        Button un = Button.of(half, "↶ Undo", model::undo);
        un.size(half, 16);
        un.enabled(model.canUndo());
        panel.add(un).at(4, 4);
        Button re = Button.of(half, "↷ Redo", model::redo);
        re.size(half, 16);
        re.enabled(model.canRedo());
        panel.add(re).at(8 + half, 4);
        float y = 22;
        y = menuItem(panel, w, y, EditorIcons.EXPORT, "Save", this::save);
        y = menuItem(panel, w, y, EditorIcons.EXPORT, "Save as…", this::saveAs);
        y = menuItem(panel, w, y, EditorIcons.IMPORT, "Load…", this::loadDialog);
        if (npcAttached) y = menuItem(panel, w, y, EditorIcons.EXPORT, "NPC preset…", this::saveNpcPreset);
        y = menuItem(panel, w, y, EditorIcons.INFO, "Quests…", () -> QuestStudioScreen.open(this, ""));
        y = menuItem(panel, w, y, EditorIcons.OPTIONS, "Settings", this::editorSettings);
        y = menuItem(panel, w, y, EditorIcons.INFO, "Keys", () -> KeyReference.open(canvas, width, height));
        menuItem(panel, w, y, null, "Close editor", this::onClose);
        canvas.showPopup(canvas.find("menu"), panel);
    }

    private float menuItem(net.ledok.vectorlib.client.canvas.CanvasGroup panel, float w, float y, @Nullable String icon, String label, Runnable action) {
        float bw = w - 8;
        Button b = Button.of(bw, (icon != null ? "    " : "") + label, () -> { canvas.closePopups(); action.run(); }).align(TextNode.Align.LEFT);
        b.size(bw, 16);
        panel.add(b).at(4, y);
        if (icon != null) {
            var img = EditorIcons.of(icon, 0, 0, 12).at(8, y + 2);
            img.pickable(false);
            panel.add(img);
        }
        return y + 18;
    }

    private net.ledok.vectorlib.client.canvas.CanvasGroup loadList;
    private float loadListWidth;

    /** Popup listing every saved dialog (fetched from the server), plus a free id field. */
    private void loadDialog() {
        float w = Math.min(300, width - 40), h = Math.min(230, height - 40);
        var popup = new net.ledok.vectorlib.client.canvas.CanvasGroup();
        popup.at((width - w) / 2, (height - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(net.ledok.vectorlib.client.canvas.Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of("Load dialog").at(8, 8).color(0xFF7DF9FF).shadow(true));
        popup.add(Button.of(16, "✕", canvas::closePopups).size(16, 16)).at(w - 22, 6);
        TextField field = new TextField(w - 16, model.id().toString(), null);
        field.size(w - 16, 16);
        popup.add(field).at(8, 24);
        float y = 44;
        if (model.isDirty()) {
            popup.add(TextNode.of("§eUnsaved changes will be lost.").at(8, y).scale(0.8f));
            y += 12;
        }
        loadListWidth = w - 16 - 8; // minus the scrollbar
        loadList = new net.ledok.vectorlib.client.canvas.CanvasGroup();
        loadList.add(TextNode.of("§7fetching list…").at(0, 2).scale(0.8f));
        var scroll = new net.ledok.vectorlib.client.canvas.widget.ScrollPanel(w - 16, h - y - 28, loadList);
        popup.add(scroll).at(8, y);
        Runnable confirm = () -> {
            ResourceLocation id = ResourceLocation.tryParse(field.text().trim());
            if (id == null) { status.text("§cinvalid dialog id"); return; }
            requestLoad(id);
        };
        field.onSubmit(confirm);
        popup.add(Button.of(80, "Load", confirm).size(80, 16)).at(w - 172, h - 24);
        popup.add(Button.of(80, "Cancel", canvas::closePopups).size(80, 16)).at(w - 88, h - 24);
        canvas.showPopup(null, popup);
        input.focus(field);
        DialogNetwork.INSTANCE.sendToServer(new EditorPayloads.RequestDialogList());
    }

    /** Popup asking for a preset name; the server bundles appearance + dialogs into one file. */
    private void saveNpcPreset() {
        var npc = npcEntity();
        if (npc == null) { status.text("§cno NPC attached to this editor"); return; }
        float w = 280, h = 92;
        var popup = new net.ledok.vectorlib.client.canvas.CanvasGroup();
        popup.at((width - w) / 2, (height - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(net.ledok.vectorlib.client.canvas.Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of("Save NPC preset (appearance + dialogs)").at(8, 8).color(0xFFFFFFFF).maxWidth((int) (w - 16)));
        String suggestion = npc.getName().getString().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
        TextField field = new TextField(w - 16, suggestion, null);
        field.size(w - 16, 16);
        popup.add(field).at(8, 24);
        popup.add(TextNode.of("§7One file in the world's preset folder; spawn it with /npcs_ld npc spawn preset.")
                .at(8, 44).scale(0.75f).maxWidth((int) (w - 16)));
        Runnable confirm = () -> {
            String name = field.text().trim();
            if (name.isEmpty()) return;
            canvas.closePopups();
            if (blockedByErrors()) return;
            String json = written();
            if (json == null) return;
            status.text("§7saving preset…");
            SENT.add(new Sent(this, model.id(), model.root(), true));
            DialogNetwork.INSTANCE.sendToServer(new EditorPayloads.SaveNpcPreset(npcEntityId, model.id(), json, name));
        };
        field.onSubmit(confirm);
        popup.add(Button.of(80, "Save", confirm).size(80, 16)).at(w - 172, h - 24);
        popup.add(Button.of(80, "Cancel", canvas::closePopups).size(80, 16)).at(w - 88, h - 24);
        canvas.showPopup(null, popup);
        input.focus(field);
    }

    private void requestLoad(ResourceLocation id) {
        canvas.closePopups();
        loadList = null;
        letGo(); // the window said that they will be lost
        status.text("§7loading " + id + "…");
        DialogNetwork.INSTANCE.sendToServer(new EditorPayloads.RequestOpen(id, npcEntityId));
    }

    /** The server's answer to the Load… list request. */
    public static void onDialogList(EditorPayloads.DialogList payload) {
        if (current == null || Minecraft.getInstance().screen != current || current.loadList == null) return;
        current.fillLoadList(payload.ids());
    }

    private void fillLoadList(List<String> ids) {
        loadList.clear();
        if (ids.isEmpty()) {
            loadList.add(TextNode.of("§7(no saved dialogs)").at(0, 2).scale(0.8f));
            return;
        }
        float y = 0;
        for (String id : ids) {
            boolean writable = id.startsWith(DialogManager.WORLD_NAMESPACE + ":") || id.startsWith(DialogManager.CONFIG_NAMESPACE + ":");
            Button b = Button.of(loadListWidth, writable ? id : "§7" + id, () -> {
                ResourceLocation rl = ResourceLocation.tryParse(id);
                if (rl != null) requestLoad(rl);
            }).align(TextNode.Align.LEFT);
            if (!writable) b.secondary(Component.literal("read-only"));
            b.size(loadListWidth, 14);
            loadList.add(b).at(0, y);
            y += 16;
        }
        loadList.add(Shapes.rect(0, y, 1, 1).fill(0)); // extend bounds to the last row
    }

    /** Editor preferences: wire style and grid snapping (persisted per client). */
    private void editorSettings() {
        EditorSettings s = EditorSettings.get();
        float w = Math.min(320, width - 40), h = 218;
        var popup = new net.ledok.vectorlib.client.canvas.CanvasGroup();
        float px = (width - w) / 2, py = (height - h) / 2;
        popup.at(px, py);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(net.ledok.vectorlib.client.canvas.Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of("Editor settings").at(8, 8).color(0xFF7DF9FF).shadow(true));
        popup.add(Button.of(16, "✕", canvas::closePopups).size(16, 16)).at(w - 22, 6);
        popup.add(TextNode.of("wire style").at(8, 26).color(0xFFB0B0B0).scale(0.8f));
        var styles = List.of(EditorSettings.WireStyle.values());
        var dd = new net.ledok.vectorlib.client.canvas.widget.Dropdown<>(w - 16, styles, s.wireStyle,
                st -> Component.literal(switch (st) { case CURVES -> "Curves"; case DIRECT -> "Direct"; case SQUARE -> "2D (right angles)"; }),
                st -> { s.wireStyle = st; s.save(); });
        dd.size(w - 16, 16);
        popup.add(dd).at(8, 36);
        popup.add(net.ledok.vectorlib.client.canvas.widget.Toggle.of(w - 16, "color wires by branch", s.colorWires,
                v -> { s.colorWires = v; s.save(); })).at(8, 60);
        popup.add(net.ledok.vectorlib.client.canvas.widget.Toggle.of(w - 16, "snap nodes to grid", s.snapNodes,
                v -> { s.snapNodes = v; s.save(); })).at(8, 78);
        snapRow(popup, w, 94, true,
                s.nodeGridX, v -> { s.nodeGridX = v; s.save(); },
                s.nodeGridY, v -> { s.nodeGridY = v; s.save(); });
        popup.add(net.ledok.vectorlib.client.canvas.widget.Toggle.of(w - 16, "snap wire points to grid", s.snapWaypoints,
                v -> { s.snapWaypoints = v; s.save(); })).at(8, 118);
        snapRow(popup, w, 134, false,
                s.waypointGridX, v -> { s.waypointGridX = v; s.save(); },
                s.waypointGridY, v -> { s.waypointGridY = v; s.save(); });
        popup.add(TextNode.of("Snapping is live while dragging; 'apply' snaps what is already placed.")
                .at(8, 158).color(0xFF909090).scale(0.75f).maxWidth((int) (w - 16)));
        popup.add(Button.of(80, "Done", canvas::closePopups).size(80, 16)).at(w - 88, h - 24);
        canvas.showPopup(null, popup);
    }

    /** "Horizontal [ ] Vertical [ ] [apply ▾]" — the apply menu snaps existing nodes / wire points. */
    private void snapRow(net.ledok.vectorlib.client.canvas.CanvasGroup popup, float w, float y, boolean nodes,
                         int gx, java.util.function.IntConsumer setX, int gy, java.util.function.IntConsumer setY) {
        popup.add(TextNode.of("Horizontal").at(8, y + 4).color(0xFFB0B0B0).scale(0.8f));
        popup.add(gridField(gx, setX)).at(58, y);
        popup.add(TextNode.of("Vertical").at(114, y + 4).color(0xFFB0B0B0).scale(0.8f));
        popup.add(gridField(gy, setY)).at(154, y);
        Button apply = Button.of(54, "apply ▾", null);
        apply.onClick(() -> {
            var menu = net.ledok.vectorlib.client.canvas.widget.ContextMenu.create().width(140);
            menu.item("Everything", () -> view.applySnap(nodes, GraphView.SnapScope.EVERYTHING));
            menu.item("Current level", () -> view.applySnap(nodes, GraphView.SnapScope.LEVEL));
            menu.item("Current level & below", () -> view.applySnap(nodes, GraphView.SnapScope.LEVEL_AND_BELOW));
            boolean any = nodes ? !view.selection().isEmpty() : view.selectedWaypoints() > 0;
            menu.item(new net.ledok.vectorlib.client.canvas.widget.ContextMenu.Item(Component.literal("Selected"),
                    () -> view.applySnap(nodes, GraphView.SnapScope.SELECTED), any));
            float[] at = popup.localToRoot(w - 62, y + 16);
            menu.open(canvas, at[0], at[1], apply);
        });
        apply.size(54, 16);
        popup.add(apply).at(w - 62, y);
    }

    private TextField gridField(int value, java.util.function.IntConsumer onChange) {
        TextField f = new TextField(48, String.valueOf(value), t -> {
            try { onChange.accept(Integer.parseInt(t.trim())); } catch (NumberFormatException ignored) {}
        });
        f.filter(t -> t.isEmpty() || t.matches("\\d{1,3}"));
        f.size(48, 16);
        return f;
    }

    private void groupSelection() {
        String id = model.groupNodes(view.selection(), "Group");
        if (id != null) view.selectIds(List.of(id));
    }

    /** Popup with the graph's own fields (title, comment); id changes go through Save as. */
    private void graphSettings() {
        float w = Math.min(320, width - 40), h = 132;
        var popup = new net.ledok.vectorlib.client.canvas.CanvasGroup();
        popup.at((width - w) / 2, (height - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(net.ledok.vectorlib.client.canvas.Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of("Graph settings").at(8, 8).color(0xFF7DF9FF).shadow(true));
        popup.add(Button.of(16, "✕", canvas::closePopups).size(16, 16)).at(w - 22, 6);
        popup.add(TextNode.of("id  §7" + model.id() + "  (change with File ▸ Save as)").at(8, 24).color(0xFFB0B0B0).scale(0.8f).maxWidth((int) (w - 16)));
        popup.add(TextNode.of("title").at(8, 40).color(0xFFB0B0B0).scale(0.8f));
        Object titleKey = new Object(), commentKey = new Object();
        TextField t = new TextField(w - 16, model.graph().title().orElse(""), s -> model.edit(model.graph().withTitle(s.isBlank() ? null : s), titleKey));
        t.size(w - 16, 16);
        popup.add(t).at(8, 50);
        popup.add(TextNode.of("comment").at(8, 74).color(0xFFB0B0B0).scale(0.8f));
        TextField c = new TextField(w - 16, model.graph().comment().orElse(""), s -> model.edit(new DialogGraph(model.graph().title(),
                s.isBlank() ? java.util.Optional.empty() : java.util.Optional.of(s), new java.util.ArrayList<>(model.graph().nodes().values()),
                model.graph().edges(), model.graph().entries()), commentKey));
        c.size(w - 16, 16);
        popup.add(c).at(8, 84);
        popup.add(Button.of(80, "Done", () -> { canvas.closePopups(); model.breakCoalescing(); }).size(80, 16)).at(w - 88, h - 24);
        canvas.showPopup(title, popup);
        input.focus(t);
    }

    // ---------------------------------------------------------------- saving

    private void save() {
        if (isWritable(model.id())) save(model.id());
        else saveAs();
    }

    private void save(ResourceLocation id) {
        if (blockedByErrors()) return;
        save(id, id.equals(savedId) ? savedVersion : 0);
    }

    /** @param version what the dialog that is to be replaced is like; 0 when there is none */
    private void save(ResourceLocation id, int version) {
        String json = written();
        if (json == null) return;
        SENT.add(new Sent(this, id, model.root(), false));
        DialogNetwork.INSTANCE.sendToServer(new EditorPayloads.Save(id, json, npcEntityId, version));
        status.text("§7saving " + id + "…");
    }

    /** The dialog as JSON; null, with the reason in the status line, when a value in it is one that can't be written. */
    private @Nullable String written() {
        try {
            return DialogManager.toJson(model.root());
        } catch (RuntimeException e) {
            NpcsLd.LOGGER.warn("Dialog {} can't be written", model.id(), e);
            say(false, Component.literal("not saved: " + reason(e)));
            return null;
        }
    }

    /** A save on its way, of a dialog or (then the dialog itself stays unsaved) of a preset. */
    private record Sent(GraphEditorScreen from, ResourceLocation id, DialogGraph root, boolean preset) {}

    /** The server answers them in this order; the screen may be hidden behind another by then. */
    private static final java.util.Deque<Sent> SENT = new java.util.ArrayDeque<>();

    /** The connection is gone, and with it the answers. */
    public static void onDisconnected() { SENT.clear(); }

    /** Somebody else's work would be lost: the author's word is needed for it. */
    private void askOverwrite(EditorPayloads.SaveResult there) {
        float w = Math.min(320, width - 40), h = 84;
        var popup = new net.ledok.vectorlib.client.canvas.CanvasGroup();
        popup.at((width - w) / 2, (height - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(net.ledok.vectorlib.client.canvas.Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of(there.dialogId().equals(savedId)
                ? "Somebody else changed " + there.dialogId() + " since you opened it. Saving now puts yours in its place, and theirs is lost."
                : "There is a dialog called " + there.dialogId() + " already. Saving puts yours in its place.").at(8, 10).maxWidth((int) (w - 16)));
        popup.add(Button.of(100, "Overwrite", () -> { canvas.closePopups(); save(there.dialogId(), there.version()); }).size(100, 16)).at(w - 192, h - 24);
        popup.add(Button.of(80, "Cancel", canvas::closePopups).size(80, 16)).at(w - 88, h - 24);
        canvas.showPopup(null, popup);
    }

    private static boolean isWritable(ResourceLocation id) {
        return DialogManager.WORLD_NAMESPACE.equals(id.getNamespace()) || DialogManager.CONFIG_NAMESPACE.equals(id.getNamespace());
    }

    /** Popup asking for a target id ({@code world:} or {@code config:}). */
    private void saveAs() {
        String suggestion = isWritable(model.id()) ? model.id().toString() : DialogManager.WORLD_NAMESPACE + ":" + model.id().getPath();
        float w = 260, h = 78;
        var popup = new net.ledok.vectorlib.client.canvas.CanvasGroup();
        popup.at((width - w) / 2, (height - h) / 2);
        popup.add(net.ledok.vectorlib.client.canvas.Shapes.roundRect(0, 0, w, h, 4).fill(0xF8282828).stroke(net.ledok.vectorlib.client.canvas.Stroke.of(0xFF505050, 1)));
        popup.add(TextNode.of("Save as (world:<path> or config:<path>)").at(8, 8).color(0xFFFFFFFF));
        TextField field = new TextField(w - 16, suggestion, null);
        field.size(w - 16, 16);
        popup.add(field).at(8, 24);
        Runnable confirm = () -> {
            ResourceLocation id = ResourceLocation.tryParse(field.text().trim());
            if (id == null || !isWritable(id)) { status.text("§cinvalid id: use world:<path> or config:<path>"); return; }
            canvas.closePopups();
            save(id);
        };
        field.onSubmit(confirm);
        popup.add(Button.of(80, "Save", confirm).size(80, 16)).at(w - 172, 50);
        popup.add(Button.of(80, "Cancel", canvas::closePopups).size(80, 16)).at(w - 88, 50);
        canvas.showPopup(null, popup);
        input.focus(field);
    }

    /** Errors block saving (the server checks too); show the count and keep the graph dirty. */
    private boolean blockedByErrors() {
        long errors = GraphValidator.validate(model.root()).stream().filter(p -> p.severity() == GraphValidator.Severity.ERROR).count();
        if (errors == 0) return false;
        status.text("§cnot saved: " + errors + " error(s) — open Problems to fix them");
        statusHold = System.currentTimeMillis() + 4000;
        return true;
    }

    public static void onSaveResult(EditorPayloads.SaveResult result) {
        if (SENT.stream().noneMatch(s -> s.id().equals(result.dialogId()))) return;
        Sent sent = SENT.poll();
        while (!sent.id().equals(result.dialogId())) sent = SENT.poll(); // one that never got its answer
        sent.from().answered(sent, result);
    }

    private void answered(Sent sent, EditorPayloads.SaveResult result) {
        if (!sent.preset()) {
            if (result.ok()) {
                savedId = result.dialogId();
                savedVersion = result.version();
                if (!savedId.equals(model.id())) model.id(savedId);
                model.markSaved(sent.root());
                if (kept != null) { // the screen is away: what it left behind is saved now, or begins from here
                    EditorDrafts.drop(kept);
                    kept = null;
                    if (model.isDirty()) keepDraft();
                }
            } else if (result.changed()) askOverwrite(result);
        }
        say(result.ok(), Component.literal(result.message()));
    }

    private long statusHold;

    /** List every problem; clicking one selects and centres the node. */
    private void showProblems() {
        List<GraphValidator.Problem> problems = GraphValidator.validate(model.root());
        var menu = net.ledok.vectorlib.client.canvas.widget.ContextMenu.create().width(Math.min(width - 20, 420));
        if (problems.isEmpty()) menu.item("No problems", () -> {});
        for (GraphValidator.Problem p : problems) {
            String where = p.nodeId() == null ? (p.path().isEmpty() ? "graph" : p.path()) : (p.path().isEmpty() ? "" : p.path() + "/") + p.nodeId();
            String label = (p.severity() == GraphValidator.Severity.ERROR ? "§c✖ " : "§e⚠ ") + "§f" + where + "§7: " + p.message();
            menu.item(label, () -> {
                // Navigate to the problem's level, then select the node.
                model.exitTo(0);
                if (!p.path().isEmpty()) for (String g : p.path().split("/")) model.enter(g);
                if (p.nodeId() != null) { view.openNode(p.nodeId()); view.focusNode(p.nodeId()); }
            });
        }
        menu.open(canvas, width - 136, TOOLBAR, canvas.find("problems"));
    }

    private void refreshStatus() {
        String name = (model.isDirty() ? "* " : "") + model.id();
        var font = Minecraft.getInstance().font;
        int avail = (int) (title.width() - 8);
        if (font.width(name) > avail) name = font.plainSubstrByWidth(name, Math.max(0, avail - font.width("…"))) + "…";
        title.label(Component.literal(name));
        layoutStatus();
        if (System.currentTimeMillis() < statusHold) return; // keep the save message visible for a moment
        float titleW = Math.max(60, width - RIGHT_GROUP - titleX() - 8);
        title.size(Math.min(titleW, model.path().isEmpty() ? 260 : 140), 16);
        crumbs.at(titleX() + title.width(), 0);
        rebuildCrumbs();
        List<GraphValidator.Problem> problems = GraphValidator.validate(model.root());
        long errors = problems.stream().filter(p -> p.severity() == GraphValidator.Severity.ERROR).count();
        int selCount = view.selection().size() + view.selectedWaypoints();
        String sel = selCount > 1 ? " · §b" + selCount + " selected§r" : "";
        status.text(model.graph().nodes().size() + " nodes, " + model.graph().edges().size() + " edges" + sel + " · "
                + (problems.isEmpty() ? "§avalid" : errors > 0 ? "§c" + errors + " error(s), " + (problems.size() - errors) + " warning(s)" : "§e" + problems.size() + " warning(s)")
                );
        var btn = canvas.find("problems");
        if (btn instanceof Button b) b.label(Component.literal(problems.isEmpty() ? "Problems" : (errors > 0 ? "§c" : "§e") + "Problems (" + problems.size() + ")"));
    }

    /** Breadcrumb buttons after the graph name: one per opened group; clicking one goes back to that level. */
    private void rebuildCrumbs() {
        crumbs.clear();
        List<String> titles = model.pathTitles();
        float x = 0;
        var font = Minecraft.getInstance().font;
        for (int i = 0; i < titles.size(); i++) {
            int depth = i + 1;
            String t = titles.get(i);
            float bw = Math.min(120, font.width(t) + 12);
            crumbs.add(TextNode.of("▸").at(x + 2, 8).color(0xFF909090));
            Button b = Button.of(bw, t, () -> model.exitTo(depth)).align(TextNode.Align.LEFT);
            b.size(bw, 16);
            b.enabled(depth < titles.size());
            crumbs.add(b).at(x + 10, 4);
            x += bw + 14;
        }
        crumbs.visible(!titles.isEmpty());
        title.visible(true);
    }

    @Override
    protected void drawBackground(GuiGraphics graphics) {
        graphics.fill(0, 0, width, height, 0xFF202020); // opaque: the world behind is a distraction while editing
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        net.ledok.npcsld.client.dialog.InlineIcons.beginFrame(); // item icons in the text editor's preview
        super.render(graphics, mouseX, mouseY, partialTick);
        net.ledok.npcsld.client.dialog.InlineIcons.renderTooltip(graphics, font, mouseX, mouseY, node -> {
            var hit = canvas.pick(mouseX, mouseY); // placed at 0,0 at scale 1: canvas units are GUI pixels
            // The styled preview's canvas is drawn by a host node, not adopted: the pick ends at the host.
            return hit != null && (hit.path().contains(node)
                    || hit.path().stream().anyMatch(n -> n instanceof StyledPreview.Host h && h.hosts(node)));
        });
        if (mode == Mode.GRAPH) return;
        if (canvas.hasPopup()) return; // the 3D preview and item icons would punch through open menus
        var npc = npcEntity();
        if (npc == null) return;
        float[] r = switch (mode) {
            case NPC -> npcPanel.previewRect();
            case POSE -> posePanel.previewRect();
            case EQUIP -> equipPanel.previewRect();
            default -> null;
        };
        if (r != null) {
            int pad = 8;
            int x1 = (int) r[0] + pad, y1 = (int) r[1] + pad, x2 = (int) r[2] - pad, y2 = (int) r[3] - pad;
            int scale = EntityPreview.fitScale(y2 - y1, npc);
            if (mode == Mode.POSE) {
                // Rigid: the pose (and nothing else) decides where every part points.
                EntityPreview.render(graphics, x1, y1, x2, y2, Math.round(scale * posePanel.previewZoom()),
                        posePanel.previewYaw(), posePanel.previewPitch(), 0, 0, npc);
            } else {
                EntityPreview.renderFollowMouse(graphics, x1, y1, x2, y2, scale, mouseX, mouseY, npc);
            }
        }
        if (mode == Mode.EQUIP) {
            float[][] slots = equipPanel.slotCorners();
            if (slots != null) {
                for (int i = 0; i < slots.length; i++) {
                    var stack = npc.getItemBySlot(EquipmentPanel.SLOTS[i]);
                    if (!stack.isEmpty()) {
                        graphics.renderItem(stack, (int) slots[i][0] + 2, (int) slots[i][1] + 2);
                        graphics.renderItemDecorations(font, stack, (int) slots[i][0] + 2, (int) slots[i][1] + 2);
                    }
                }
            }
            float[][] inv = equipPanel.invCorners();
            var player = Minecraft.getInstance().player;
            if (inv != null && player != null) {
                for (int i = 0; i < inv.length; i++) {
                    var stack = player.getInventory().getItem(i);
                    if (!stack.isEmpty()) {
                        graphics.renderItem(stack, (int) inv[i][0] + 2, (int) inv[i][1] + 2);
                        graphics.renderItemDecorations(font, stack, (int) inv[i][0] + 2, (int) inv[i][1] + 2);
                    }
                }
            }
        }
    }

    @Override
    protected boolean onCanvasKeyPressed(int key, int modifiers) {
        if (mode != Mode.GRAPH) { // only the save shortcuts work while the NPC / pose panel is up
            if (Screen.hasControlDown() && key == 83) { if (Screen.hasShiftDown()) saveAs(); else save(); return true; }
            return false;
        }
        boolean ctrl = Screen.hasControlDown();
        if (canvas.hasPopup()) { // it stands over the graph, and often edits a node of it
            if (key == 261 || key == 259) return true;
            if (ctrl && (key == 90 || key == 89 || key == 88 || key == 86 || key == 68 || key == 71)) canvas.closePopups();
        }
        if (key == 261 || key == 259) { view.deleteSelected(); return true; }           // Delete / Backspace
        if (ctrl && key == 90) { if (Screen.hasShiftDown()) model.redo(); else model.undo(); return true; } // Ctrl+Z
        if (ctrl && key == 89) { model.redo(); return true; }                                 // Ctrl+Y
        if (ctrl && key == 83) { if (Screen.hasShiftDown()) saveAs(); else save(); return true; } // Ctrl+S / Ctrl+Shift+S
        if (ctrl && key == 67) { view.copySelection(); return true; }                          // Ctrl+C
        if (ctrl && key == 88) { view.cutSelection(); return true; }                           // Ctrl+X
        if (ctrl && key == 86) { view.paste(); return true; }                                  // Ctrl+V
        if (ctrl && key == 68) { view.duplicate(); return true; }                              // Ctrl+D duplicate
        if (ctrl && key == 65) { view.selectIds(model.graph().nodes().keySet()); return true; } // Ctrl+A
        if (ctrl && key == 71) { groupSelection(); return true; }                                // Ctrl+G
        return false;
    }

    // ---------------------------------------------------------------- leaving with unsaved changes

    /** Where this dialog is from; asked at the beginning, as the connection may be what goes away. */
    private final String server = EditorDrafts.server();
    /** Just opened: unsaved work on this dialog from before is still to be offered. */
    private boolean offer;
    /** What this screen left behind when it went away. */
    private EditorDrafts.@Nullable Draft kept;
    /** The author was told that the changes will be lost, and made no other since. */
    private boolean letGo;

    void letGo() {
        letGo = true;
        if (kept != null) { EditorDrafts.drop(kept); kept = null; }
    }

    private void keepDraft() {
        kept = EditorDrafts.Draft.of(model.root(), savedId, savedVersion);
        EditorDrafts.keep(server, model.id(), kept);
    }

    private void offerDraft(EditorDrafts.Draft draft) {
        // Looking elsewhere waits for the answer, which may change what there is to see.
        QuestLibrary.Place at = focus;
        String quest = insert;
        focus = null;
        insert = null;
        Runnable then = () -> { focus = at; insert = quest; arrive(); };
        ask(model.id() + " was left with unsaved changes. Continue with your unsaved changes?", "Continue", () -> {
            EditorDrafts.drop(draft);
            savedId = draft.savedId();
            savedVersion = draft.savedVersion();
            model.exitTo(0);
            model.editRoot(draft.read());
            then.run();
        }, "Discard", () -> {
            EditorDrafts.drop(draft);
            then.run();
        });
    }

    private void ask(String text, String yes, Runnable onYes, String no, Runnable onNo) {
        float w = Math.min(280, width - 20), h = 78;
        var popup = new net.ledok.vectorlib.client.canvas.CanvasGroup();
        popup.at((width - w) / 2, (height - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(net.ledok.vectorlib.client.canvas.Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of(text).at(8, 10).maxWidth((int) (w - 16)));
        popup.add(Button.of(100, yes, () -> { canvas.closePopups(); onYes.run(); }).size(100, 16)).at(w - 192, h - 24);
        popup.add(Button.of(80, no, () -> { canvas.closePopups(); onNo.run(); }).size(80, 16)).at(w - 88, h - 24);
        canvas.showPopup(null, popup);
    }

    @Override
    public void onClose() {
        if (model.isDirty()) ask("The changes in " + model.id() + " are not saved.", "Close anyway", this::close, "Cancel", () -> {});
        else close();
    }

    private void close() {
        letGo();
        super.onClose();
    }

    @Override
    public void removed() {
        if (current == this) current = null;
        if (model.isDirty() && !letGo) keepDraft();
        super.removed();
    }

    @Override
    public boolean shouldCloseOnEsc() {
        if (view.isWireActive()) { view.cancelWire(); return false; }
        if (canvas.hasPopup()) { canvas.closePopups(); return false; }
        if (mode == Mode.POSE || mode == Mode.EQUIP) { setMode(Mode.NPC); return false; } // sub-panels → NPC editor
        if (mode == Mode.NPC) { setMode(Mode.GRAPH); return false; }
        if (!model.path().isEmpty()) { model.exitTo(model.path().size() - 1); return false; } // leave the group first
        return super.shouldCloseOnEsc();
    }
}
