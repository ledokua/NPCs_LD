package net.ledok.npcsld.client.quest;

import net.ledok.npcsld.client.NpcsLdKeys;
import net.ledok.npcsld.quest.JournalEntry;
import net.ledok.npcsld.quest.JournalEntry.Status;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.CanvasNode;
import net.ledok.vectorlib.client.canvas.Icons;
import net.ledok.vectorlib.client.canvas.ItemStackNode;
import net.ledok.vectorlib.client.canvas.RoundedBox;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.settings.Option;
import net.ledok.vectorlib.client.canvas.settings.Settings;
import net.ledok.vectorlib.client.canvas.settings.SettingsView;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;
import net.ledok.vectorlib.client.canvas.widget.Slider;
import net.ledok.vectorlib.client.canvas.widget.TabBar;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.ledok.vectorlib.client.canvas.widget.Toggle;
import net.ledok.vectorlib.client.canvas.widget.UiSounds;
import net.ledok.vectorlib.client.canvas.widget.Widget;
import net.ledok.vectorlib.client.presentation.CanvasScreen;
import net.ledok.vectorlib.client.presentation.Placement;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The quest journal: every quest by its category on the left, the chosen one in full on the right. What is ticked "on
 * the screen" stands in the HUD list ({@link QuestTrackerHud}); the gear holds how that list looks, with the list itself
 * drawn beside the settings while they are open.
 */
public final class QuestJournalScreen extends CanvasScreen {
    private static final float W = 476, H = 276, LIST = 172, TOP = 40, FOOT = 24, CARD = 22;

    private enum Tab { NOW, DONE, MAP, PEOPLE }

    // Kept between openings of one session, so the journal comes back where it was left.
    private static Tab tab = Tab.NOW;
    private static @Nullable ResourceLocation chosen;
    private static float listScroll;
    /** The branch the map shows; null until chosen, {@link #ALL} for every one of them. */
    private static @Nullable String branch;
    private static final String ALL = "*";
    /** What is searched for, in the lists and on the map. */
    private String wanted = "";
    private @Nullable TextField search, field;
    /** The page's own size: the map takes what room the window has. */
    private float w = W, h = H;
    private static final QuestMapView.Camera CAMERA = new QuestMapView.Camera();

    private int builtJournal = -1, builtPrefs = -1, builtStandings = -1;
    private boolean settings;
    private @Nullable ScrollPanel list, detail;
    private @Nullable ResourceLocation detailOf;
    private @Nullable TextNode metres;
    private JournalEntry.@Nullable Place metresTo;
    /** The clock of the quest shown, when it has one, and the way to each of those it can be handed to. */
    private @Nullable TextNode clock;
    private @Nullable JournalEntry clockOf;
    private final Map<TextNode, JournalEntry.Place> ways = new LinkedHashMap<>();

    public QuestJournalScreen() {
        super(Component.translatable("npcs_ld.journal"), VectorCanvas.create(W, H).theme(JournalTheme.THEME), Placement.Screen.center());
        dimBackground(true);
        CAMERA.reset();
    }

    /** Open the journal, on one quest when it is given and listed. */
    public static void open(@Nullable ResourceLocation quest) {
        JournalEntry e = ClientJournal.get(quest);
        if (e != null) {
            tab = e.status().over() ? Tab.DONE : Tab.NOW;
            chosen = quest;
        }
        Minecraft.getInstance().setScreen(new QuestJournalScreen());
    }

    boolean settingsOpen() { return settings; }

    @Override
    protected void init() {
        super.init();
        fit();
        refill = true; // the window may have another size now, and the page with it
        CAMERA.reset();
    }

    /** As large as whole window pixels per unit allow, so text and the parchment's pixels stay sharp at any GUI scale. */
    private void fit() {
        var window = Minecraft.getInstance().getWindow();
        if (settings) {
            int pixels = Math.max(1, (int) Math.min(window.getWidth() / (SETTINGS_W + 12), window.getHeight() / (SETTINGS_H + 12)));
            w = SETTINGS_W;
            h = Math.min(SETTINGS_H, window.getHeight() / (float) pixels - 12);
            canvas().size(w, h);
            float scale = (float) (pixels / window.getGuiScale());
            // Beside the list, which is seen as it will be.
            float edge = (width - w * scale) / 2 - 6, clear = QuestTrackerHud.width() + 8 + w * scale / 2 - width / 2f;
            float aside = Math.min(edge, Math.max(clear, width * 0.16f));
            placement(Placement.Screen.center().scale(scale).offset((JournalPrefs.get().side == JournalPrefs.Side.LEFT ? 1 : -1) * Math.max(0, aside), 0));
            return;
        }
        boolean wide = tab == Tab.MAP;
        int pixels = Math.max(1, (int) Math.min(window.getWidth() / (W + 12), window.getHeight() / (H + 12)));
        w = wide ? Mth.clamp(window.getWidth() / (float) pixels - 24, W, 760) : W;
        h = wide ? Mth.clamp(window.getHeight() / (float) pixels - 24, H, 420) : H;
        canvas().size(w, h);
        placement(Placement.Screen.center().scale((float) (pixels / window.getGuiScale())));
    }

    @Override
    protected void onCanvasFrame(float partialTick) {
        if (refill || builtJournal != ClientJournal.version() || builtStandings != ClientStandings.version() || !settings && builtPrefs != JournalPrefs.version()) rebuild();
        if (metres != null && metresTo != null) metres.text(where(metresTo));
        if (clock != null && clockOf != null) clock.text(QuestTrackerHud.clock(clockOf)).color(QuestTrackerHud.hurry(clockOf) ? RED : JournalTheme.INK_DIM);
        ways.forEach((node, place) -> node.text(QuestTrackerHud.distance(ClientJournal.way(place))));
    }

    @Override
    protected boolean onCanvasKeyPressed(int key, int modifiers) {
        if (search != null && search.isFocused()) return false;
        if (NpcsLdKeys.TOGGLE_TRACKER.matches(key, 0)) JournalPrefs.toggle();
        else if (NpcsLdKeys.JOURNAL.matches(key, 0)) onClose();
        else return false;
        return true;
    }

    @Override
    public void onClose() {
        if (settings) { // Esc leads back to the quests first
            settings = false;
            fit();
            rebuild();
            return;
        }
        super.onClose();
    }

    // ---------------------------------------------------------------- building

    private static List<JournalEntry> entries(Tab tab) {
        List<JournalEntry> out = new ArrayList<>();
        for (JournalEntry e : ClientJournal.all()) if ((tab == Tab.NOW || tab == Tab.DONE) && !e.mapOnly() && e.status().over() == (tab == Tab.DONE)) out.add(e);
        out.sort(Comparator.comparing(JournalEntry::status));
        return out;
    }

    /** The search changed: rebuilt with the next frame, not from inside the field that is being typed in. */
    private boolean refill, typing;

    private void rebuild() {
        refill = false;
        builtJournal = ClientJournal.version();
        builtPrefs = JournalPrefs.version();
        builtStandings = ClientStandings.version();
        if (list != null) listScroll = list.scrollY();
        float detailScroll = detail == null ? 0 : detail.scrollY();
        VectorCanvas c = canvas();
        c.closePopups();
        c.clear();
        list = detail = null;
        metres = null;
        metresTo = null;
        clock = null;
        clockOf = null;
        ways.clear();
        typing = search != null && search.isFocused();
        search = null;
        if (settings) {
            settings(c);
            return;
        }
        Font font = Minecraft.getInstance().font;
        List<JournalEntry> all = entries(tab), shown = all;
        boolean many = all.size() > SEARCH_FROM;
        if (many) shown = all.stream().filter(e -> found(e.title())).toList();
        JournalEntry open = null;
        for (JournalEntry e : shown) if (e.id().equals(chosen)) open = e;
        if (open == null && !shown.isEmpty()) open = shown.get(0);
        if (tab != Tab.MAP) chosen = open == null ? null : open.id();
        List<Tab> pages = new ArrayList<>();
        if (ClientJournal.kept() || ClientStandings.all().isEmpty()) pages.addAll(List.of(Tab.NOW, Tab.DONE));
        if (hasMap()) pages.add(Tab.MAP);
        if (!ClientStandings.all().isEmpty()) pages.add(Tab.PEOPLE);
        if (!pages.contains(tab)) { // what it showed is gone: back to what there still is
            tab = pages.get(0);
            fit();
            rebuild();
            return;
        }

        c.add(JournalTheme.panel(w, h));
        c.add(TextNode.of(Component.translatable("npcs_ld.journal")).scale(1.5f).color(JournalTheme.INK).at(16, 15));
        TabBar<Tab> tabs = new TabBar<>(pages, t -> Component.translatable("npcs_ld.journal.tab." + t.name().toLowerCase(java.util.Locale.ROOT),
                t == Tab.PEOPLE ? ClientStandings.all().size() : entries(t).stream().filter(e -> t == Tab.DONE || e.status() != Status.LOCKED).count()), tab, t -> {
            tab = t;
            if (t != Tab.MAP) chosen = null; // the map keeps it in the middle
            else CAMERA.reset();
            branch = null;
            wanted = "";
            fit();
            listScroll = 0;
            list = null;
            rebuild();
        }).height(16).minTabWidth(60);
        c.add(tabs).at(Math.min(LIST + 24, w - (pages.contains(Tab.MAP) ? 76 : 56) - tabs.width()), 13);
        c.add(Button.icon(16, Icons::gear, () -> {
            settings = true;
            fit();
            rebuild();
        })).at(w - 50, 13).tooltip(Component.translatable("npcs_ld.journal.settings"));
        c.add(Button.icon(16, Icons::close, this::onClose)).at(w - 30, 13);
        c.add(Shapes.rect(12, TOP - 6, w - 24, 1).fill(JournalTheme.HAIR));

        if (tab == Tab.MAP) {
            map(c);
            return;
        }
        if (tab == Tab.PEOPLE) {
            list = c.add(new ScrollPanel(W - 24, H - TOP - 14, people(font, W - 32))).barWidth(4);
            list.at(12, TOP);
            list.scrollTo(listScroll);
            return;
        }
        if (all.isEmpty()) {
            TextNode empty = TextNode.of(Component.translatable("npcs_ld.journal.empty." + tab.name().toLowerCase(java.util.Locale.ROOT)))
                    .maxWidth(300).align(TextNode.Align.CENTER).color(JournalTheme.INK_MID);
            c.add(empty).at(W / 2, H / 2 - empty.height(font) / 2);
            return;
        }
        c.add(Shapes.rect(LIST + 16, TOP, 1, H - TOP - 14).fill(JournalTheme.HAIR));
        float under = many ? 19 : 0;
        list = c.add(new ScrollPanel(LIST, H - TOP - 14 - under, list(shown, LIST - 8))).barWidth(4);
        list.at(12, TOP + under);
        list.scrollTo(listScroll);
        search = many ? search(c, LIST - 8) : null;
        if (open == null) return;

        float left = LIST + 26, width = W - left - 12;
        boolean foot = open.status().taken();
        detail = c.add(new ScrollPanel(width, H - TOP - 14 - (foot ? FOOT : 0), detail(open, font, width - 8))).barWidth(4);
        detail.at(left, TOP);
        if (open.id().equals(detailOf)) detail.scrollTo(detailScroll);
        detailOf = open.id();
        if (foot) {
            JournalEntry shownEntry = open;
            c.add(Shapes.rect(left, H - FOOT - 12, width, 1).fill(JournalTheme.HAIR));
            c.add(new Toggle(150, Component.translatable("npcs_ld.journal.on_screen"), JournalPrefs.pinned(open.id()),
                    on -> { JournalPrefs.pin(shownEntry.id(), on); refill = true; })).at(left + 2, H - FOOT - 5);
            List<ResourceLocation> taken = ClientJournal.all().stream().filter(e -> e.status().taken()).map(JournalEntry::id).toList();
            if (taken.stream().anyMatch(id -> !id.equals(shownEntry.id()) && JournalPrefs.pinned(id))) {
                c.add(new Button(90, Component.translatable("npcs_ld.journal.only"), () -> {
                    JournalPrefs.pinOnly(shownEntry.id(), taken);
                    refill = true;
                })).at(left + width - 90, H - FOOT - 7);
            }
        }
        ClientJournal.seen(open.id());
        builtJournal = ClientJournal.version();
    }

    /** So many quests, and one no longer finds them by looking. */
    private static final int SEARCH_FROM = 10;

    private boolean found(Component title) {
        return title.getString().toLowerCase(java.util.Locale.ROOT).contains(wanted.trim().toLowerCase(java.util.Locale.ROOT));
    }

    private TextField search(VectorCanvas c, float width) {
        TextField field = this.field == null ? new TextField(width, wanted, null) : this.field;
        this.field = field;
        if (!field.text().equals(wanted)) field.text(wanted);
        field.hint(Component.translatable("npcs_ld.journal.search").getString());
        field.size(width, 15);
        field.onChange(s -> { wanted = s; refill = true; });
        c.add(field).at(12, TOP);
        if (typing) c.focus(field);
        return field;
    }

    private CanvasNode list(List<JournalEntry> shown, float width) {
        Map<String, List<JournalEntry>> byCategory = new LinkedHashMap<>();
        for (JournalEntry e : shown) byCategory.computeIfAbsent(e.category().id(), k -> new ArrayList<>()).add(e);
        CanvasGroup g = new CanvasGroup();
        float y = 2;
        for (List<JournalEntry> group : byCategory.values()) {
            JournalEntry.Category category = group.get(0).category();
            float x = 2;
            if (!category.icon().isEmpty()) {
                g.add(ItemStackNode.of(category.icon(), 2, y - 2, 12).decorations(false).stackTooltip(false));
                x = 17;
            }
            g.add(TextNode.of(category.title()).maxWidth((int) (width - x)).ellipsis(true).color(JournalTheme.INK_MID)).at(x, y);
            y += 13;
            for (JournalEntry e : group) {
                g.add(new Row(e, width)).at(0, y);
                y += Row.HEIGHT + 1;
            }
            y += 7;
        }
        return g;
    }

    /** One quest of the list: its state, its name, and for a taken one the eye that puts it on the screen or off it. */
    private final class Row extends Widget {
        static final float HEIGHT = 16, EYE = 16;
        private final JournalEntry entry;

        Row(JournalEntry entry, float width) {
            super(width, HEIGHT);
            this.entry = entry;
        }

        @Override
        protected void rebuild() {
            boolean on = entry.id().equals(chosen);
            if (on || hovered) add(RoundedBox.of(0, 0, width, height).radius(2).fill(on ? JournalTheme.ROW_ON : JournalTheme.ROW));
            add(sign(entry.status())).at(4, 4);
            boolean taken = entry.status().taken();
            boolean fresh = ClientJournal.isNew(entry.id());
            float right = taken ? EYE : 3;
            if (fresh) add(Shapes.circle(width - right - 3, height / 2, 2).fill(0xFFB3261E));
            int ink = entry.status() == Status.LOCKED || entry.status().over() ? JournalTheme.INK_DIM : JournalTheme.INK;
            add(TextNode.of(entry.title()).maxWidth((int) (width - 17 - right - (fresh ? 8 : 0))).ellipsis(true).color(ink)).at(16, 4);
            if (taken) add(eye(JournalPrefs.pinned(entry.id()))).at(width - 13, 5);
        }

        @Override
        public boolean onMouseDown(float x, float y, int button) {
            if (entry.status().taken() && (button == 1 || button == 0 && x >= width - EYE)) {
                UiSounds.click();
                JournalPrefs.pin(entry.id(), !JournalPrefs.pinned(entry.id()));
                return true;
            }
            if (button != 0) return false;
            UiSounds.click();
            chosen = entry.id();
            QuestJournalScreen.this.rebuild();
            return true;
        }

        @Override
        public Cursor cursor() { return Cursor.HAND; }
    }

    /** The same signs as over the NPCs' heads. */
    private static CanvasNode sign(Status status) {
        return switch (status) {
            case READY -> TextNode.of(Component.literal("?").withStyle(ChatFormatting.BOLD)).color(JournalTheme.GREEN);
            case AVAILABLE -> TextNode.of(Component.literal("!").withStyle(ChatFormatting.BOLD)).color(JournalTheme.GOLD);
            case ACTIVE -> Shapes.circle(3, 4, 2.2f).fill(JournalTheme.GOLD);
            case COMPLETED -> QuestTrackerHud.tick(JournalTheme.GREEN);
            case FAILED -> cross(RED);
            case LOCKED -> {
                CanvasGroup lock = new CanvasGroup();
                lock.add(Shapes.arc(3.5f, 3.2f, 1.9f, (float) Math.PI, (float) Math.PI).stroke(JournalTheme.INK_DIM, 1.1f));
                lock.add(Shapes.rect(0.6f, 3.4f, 5.8f, 4.4f).fill(JournalTheme.INK_DIM));
                yield lock;
            }
        };
    }

    private static final int RED = 0xFF9A2A1A;

    private static CanvasNode cross(int color) {
        CanvasGroup g = new CanvasGroup();
        g.add(Shapes.polyline(Stroke.of(color, 1.6f), 1, 1.4f, 6.4f, 6.8f));
        g.add(Shapes.polyline(Stroke.of(color, 1.6f), 6.4f, 1.4f, 1, 6.8f));
        return g;
    }

    // ---------------------------------------------------------------- the map

    private static final QuestMapView.Look MAP = new QuestMapView.Look(0xFFEBDAAF, 0x90533817, JournalTheme.GOLD, JournalTheme.INK, JournalTheme.INK_DIM,
            0xFF7A5A30, 0x60533817, RED);
    /** Muted, for the dark ink to stay readable on them. */
    private static final int[] GROUNDS = { 0x605B7FA8, 0x60739A4C, 0x60B07A2E, 0x60925AA0, 0x60A85A4A, 0x60438F88 };

    /** Only once some quest comes after another is there anything to draw a map of. */
    private static boolean hasMap() {
        return ClientJournal.all().stream().anyMatch(e -> !e.after().isEmpty());
    }

    /** The branches on the left (or what the search found), one of them on the map. */
    private void map(VectorCanvas c) {
        Map<String, JournalEntry> known = new LinkedHashMap<>();
        for (JournalEntry e : ClientJournal.all()) known.put(e.id().toString(), e);
        QuestBranches all = new QuestBranches(known.values().stream().map(e -> new QuestBranches.Quest(e.id().toString(), e.branch().getString(),
                e.after().stream().map(ResourceLocation::toString).toList(), e.status().over())).toList());
        if (branch == null || !branch.equals(ALL) && !all.branches().containsKey(branch)) branch = first(all, known);
        boolean finished = JournalPrefs.get().mapFinished;
        QuestBranches.View view = all.view(branch.equals(ALL) ? null : branch, finished);

        float left = 12, height = h - TOP - 12;
        if (all.branches().size() > 1 || known.size() > SEARCH_FROM) {
            float side = 126;
            list = c.add(new ScrollPanel(side, height - 19 - 18, branches(all, known, side - 8))).barWidth(4);
            list.at(12, TOP + 19);
            list.scrollTo(listScroll);
            search = search(c, side - 8);
            c.add(new Toggle(side - 8, Component.translatable("npcs_ld.journal.map.finished"), finished, on -> {
                JournalPrefs.get().mapFinished = on;
                JournalPrefs.changed();
            })).at(14, h - 26);
            c.add(Shapes.rect(side + 14, TOP, 1, height).fill(JournalTheme.HAIR));
            left += side + 6;
        }
        List<QuestMapView.Card> cards = new ArrayList<>();
        List<QuestMapView.Link> links = new ArrayList<>();
        known.forEach((id, e) -> {
            if (!view.contains(id)) return;
            for (ResourceLocation a : e.after()) {
                JournalEntry before = known.get(a.toString());
                if (before != null && view.contains(a.toString()) && (view.own().contains(id) || view.own().contains(a.toString()))) {
                    links.add(new QuestMapView.Link(a.toString(), id, before.status() != Status.COMPLETED, false));
                }
            }
            QuestMapView.Card card = card(e, known);
            boolean other = !all.branchOf(id).equals(branch) && !branch.equals(ALL);
            cards.add(other ? card.elsewhere(Component.literal("→ " + all.branchOf(id)), 0x20533817) : card);
        });
        if (cards.isEmpty()) {
            TextNode done = TextNode.of(Component.translatable("npcs_ld.journal.map.done")).maxWidth(220).align(TextNode.Align.CENTER).color(JournalTheme.INK_MID);
            c.add(done).at((left + w - 12) / 2, h / 2);
        }
        QuestMapView map = c.add(new QuestMapView(w - 12 - left, height, cards, links, chosen == null ? null : chosen.toString(), MAP, CAMERA, id -> pick(all, known, id)));
        map.at(left, TOP);
        c.add(Button.icon(16, Icons::search, map::showAll)).at(w - 70, 13).tooltip(Component.translatable("npcs_ld.journal.map.all"));
    }

    /** Where the chosen quest is, or one under way, or one to be taken. */
    private static String first(QuestBranches all, Map<String, JournalEntry> known) {
        JournalEntry on = chosen == null ? null : known.get(chosen.toString());
        if (on == null) on = known.values().stream().filter(e -> !e.mapOnly() && !e.status().over() && !e.after().isEmpty()).min(Comparator.comparing(JournalEntry::status)).orElse(null);
        if (on == null) on = known.values().stream().filter(e -> !e.mapOnly()).min(Comparator.comparing(JournalEntry::status)).orElse(null);
        return on == null ? all.branches().keySet().iterator().next() : all.branchOf(on.id().toString());
    }

    /** From another branch: go over to it. One of this branch: read it in full. */
    private void pick(QuestBranches all, Map<String, JournalEntry> known, String id) {
        JournalEntry e = known.get(id);
        if (e == null) return;
        boolean here = branch == null || branch.equals(ALL) || all.branchOf(id).equals(branch);
        if (here && e.mapOnly()) return;
        chosen = e.id();
        wanted = "";
        if (here) {
            tab = e.status().over() ? Tab.DONE : Tab.NOW;
            listScroll = 0;
            list = null;
            fit();
        } else {
            show(all.branchOf(id));
        }
        rebuild();
    }

    private void show(String branch) {
        QuestJournalScreen.branch = branch;
        CAMERA.reset();
    }

    private CanvasNode branches(QuestBranches all, Map<String, JournalEntry> known, float width) {
        CanvasGroup g = new CanvasGroup();
        float y = 2;
        if (!wanted.isBlank()) {
            for (JournalEntry e : known.values()) {
                if (!found(e.title())) continue;
                g.add(new Line(width, e.title(), sign(e.status()), null, e.id().equals(chosen), () -> {
                    chosen = e.id();
                    show(all.branchOf(e.id().toString()));
                    rebuild();
                })).at(0, y);
                y += 17;
            }
            if (y < 3) g.add(TextNode.of(Component.translatable("npcs_ld.journal.search.none")).maxWidth((int) width).color(JournalTheme.INK_DIM)).at(2, y + 2);
            return g;
        }
        if (all.branches().size() > 1) {
            g.add(new Line(width, Component.translatable("npcs_ld.journal.map.every"), null, null, ALL.equals(branch), () -> { chosen = null; show(ALL); rebuild(); })).at(0, y);
            y += 20;
        }
        for (var b : all.branches().entrySet()) {
            List<JournalEntry> of = b.getValue().stream().map(known::get).filter(e -> !e.mapOnly()).toList();
            // The sign of what is most pressing there; a tick when all that is known is done.
            Status most = of.stream().map(JournalEntry::status).min(Comparator.naturalOrder()).orElse(Status.LOCKED);
            Component count = Component.literal(of.stream().filter(e -> e.status() == Status.COMPLETED).count() + "/" + b.getValue().size());
            g.add(new Line(width, b.getKey().isEmpty() ? Component.literal("…") : Component.literal(b.getKey()), sign(most), count, b.getKey().equals(branch), () -> {
                chosen = null;
                show(b.getKey());
                rebuild();
            })).at(0, y);
            y += 17;
        }
        return g;
    }

    /** One line of the map's list. */
    private static final class Line extends Widget {
        private final Component text;
        private final @Nullable CanvasNode sign;
        private final @Nullable Component count;
        private final boolean on;
        private final Runnable pick;

        Line(float width, Component text, @Nullable CanvasNode sign, @Nullable Component count, boolean on, Runnable pick) {
            super(width, 16);
            this.text = text;
            this.sign = sign;
            this.count = count;
            this.on = on;
            this.pick = pick;
        }

        @Override
        protected void rebuild() {
            if (on || hovered) add(RoundedBox.of(0, 0, width, height).radius(2).fill(on ? JournalTheme.ROW_ON : JournalTheme.ROW));
            if (sign != null) add(sign).at(4, 4);
            float left = sign == null ? 4 : 16, right = count == null ? 3 : Minecraft.getInstance().font.width(count) + 7;
            add(TextNode.of(text).maxWidth((int) (width - left - right)).ellipsis(true).color(JournalTheme.INK)).at(left, 4);
            if (count != null) add(TextNode.of(count).align(TextNode.Align.RIGHT).color(JournalTheme.INK_DIM)).at(width - 3, 4);
        }

        @Override
        public boolean onMouseDown(float x, float y, int button) {
            if (button != 0) return false;
            UiSounds.click();
            pick.run();
            return true;
        }

        @Override public Cursor cursor() { return Cursor.HAND; }
    }

    private static QuestMapView.Card card(JournalEntry e, Map<String, JournalEntry> known) {
        Component line = Component.empty();
        if (e.status() == Status.READY) line = Component.translatable("npcs_ld.journal.ready");
        else if (e.status().taken()) line = e.objectives().stream().filter(o -> !o.done()).findFirst().map(JournalEntry.Objective::text).orElse(Component.empty());
        else if (e.status() == Status.AVAILABLE) line = e.giver();
        List<Component> tip = new ArrayList<>();
        if (e.mapOnly()) {
            tip.add(Component.translatable("npcs_ld.journal.map.locked"));
            for (ResourceLocation a : e.after()) if (known.containsKey(a.toString())) tip.add(Component.translatable("npcs_ld.journal.map.after", known.get(a.toString()).title()).withStyle(ChatFormatting.GRAY));
        }
        int ground = e.category().title().getString().isEmpty() ? 0x30533817 : GROUNDS[Math.floorMod(e.category().id().hashCode(), GROUNDS.length)];
        int edge = switch (e.status()) {
            case READY, COMPLETED -> JournalTheme.GREEN;
            case ACTIVE, AVAILABLE -> JournalTheme.GOLD;
            case FAILED -> RED;
            case LOCKED -> 0x60533817;
        };
        ItemStack icon = !e.rewards().isEmpty() ? e.rewards().get(0) : e.recipients().stream().flatMap(r -> r.rewards().stream()).findFirst().orElse(ItemStack.EMPTY);
        return new QuestMapView.Card(e.id().toString(), e.category().title(), ground, e.title(), line, edge, sign(e.status()), icon, e.status() == Status.LOCKED, tip);
    }

    // ---------------------------------------------------------------- how people regard the player

    private static CanvasNode people(Font font, float width) {
        CanvasGroup g = new CanvasGroup();
        float y = 4;
        for (net.ledok.npcsld.network.ReputationPayloads.Standing s : ClientStandings.all()) {
            int at = s.levelAt(s.points());
            var level = at < 0 ? null : s.levels().get(at);
            var next = at + 1 < s.levels().size() ? s.levels().get(at + 1) : null;
            if (!s.icon().isEmpty()) g.add(ItemStackNode.of(s.icon(), 4, y + 2, 18).decorations(false).stackTooltip(false));
            float left = 30, right = width - 4;
            int color = level == null ? JournalTheme.GOLD : 0xFF000000 | level.color();
            Component standing = level == null ? Component.empty() : level.title();
            float named = font.width(standing);
            g.add(TextNode.of(s.title()).maxWidth((int) (right - left - named - 24)).ellipsis(true).color(JournalTheme.INK)).at(left, y);
            if (level != null) {
                g.add(TextNode.of(standing).align(TextNode.Align.RIGHT).color(JournalTheme.INK)).at(right, y);
                g.add(Shapes.circle(right - named - 7, y + 4, 3).fill(0xFF3B2612));
                g.add(Shapes.circle(right - named - 7, y + 4, 2.3f).fill(color));
            }
            y += 12;
            // Within the level: that is the way the player still has to go. The first and the last end at the limits.
            float from = level == null || at == 0 ? s.min() : level.at(), to = next == null ? s.max() : next.at();
            float part = to <= from ? 1 : Mth.clamp((s.points() - from) / (to - from), 0, 1);
            g.add(RoundedBox.of(left, y, right - left, 5).radius(2).fill(0x70533817));
            if (part > 0.01f) g.add(RoundedBox.of(left, y, (right - left) * part, 5).radius(2).fill(color));
            y += 8;
            if (s.numbers()) {
                Component points = next == null ? Component.literal(String.valueOf(s.points()))
                        : Component.translatable("npcs_ld.journal.people.next", s.points(), next.at(), next.title());
                g.add(TextNode.of(points).maxWidth((int) (right - left)).ellipsis(true).color(JournalTheme.INK_MID)).at(left, y);
                y += 11;
            }
            if (!s.description().getString().isBlank()) {
                TextNode words = TextNode.of(s.description()).maxWidth((int) (right - left)).color(JournalTheme.INK_DIM);
                g.add(words).at(left, y);
                y += words.height(font) + 2;
            }
            y += 4;
            g.add(Shapes.rect(4, y, width - 8, 1).fill(JournalTheme.HAIR));
            y += 6;
        }
        return g;
    }

    /** Open, or faint and crossed out. */
    private static CanvasNode eye(boolean open) {
        int color = open ? JournalTheme.INK_MID : 0x60533817;
        CanvasGroup g = new CanvasGroup();
        g.add(Shapes.quadBezier(0, 3, 5, -2.4f, 10, 3, Stroke.of(color, 1)));
        g.add(Shapes.quadBezier(0, 3, 5, 8.4f, 10, 3, Stroke.of(color, 1)));
        g.add(Shapes.circle(5, 3, 1.6f).fill(color));
        if (!open) g.add(Shapes.polyline(Stroke.of(JournalTheme.INK_DIM, 1.2f), 1, 7, 9, -1));
        return g;
    }

    private static Component where(JournalEntry.Place place) {
        Component far = QuestTrackerHud.distance(ClientJournal.way(place));
        return place.at().map(at -> {
            String spot = at.pos().getX() + " " + at.pos().getY() + " " + at.pos().getZ();
            return (Component) (far.getString().isEmpty() ? Component.literal(spot) : Component.translatable("npcs_ld.journal.where", far, spot));
        }).orElse(far);
    }

    private CanvasNode detail(JournalEntry e, Font font, float width) {
        CanvasGroup g = new CanvasGroup();
        float y = 2;
        TextNode title = TextNode.of(e.title()).scale(1.4f).maxWidth((int) width).color(JournalTheme.INK);
        g.add(title).at(0, y);
        y += title.height(font) + 4;
        boolean named = !e.giver().getString().isEmpty();
        JournalEntry.Place place = e.status().over() ? null : e.target().or(e::giverAt).orElse(null);
        if (named || place != null) {
            TextNode giver = TextNode.of(e.giver()).color(JournalTheme.GOLD);
            g.add(giver).at(0, y);
            if (place != null) {
                metresTo = place;
                metres = TextNode.of(where(place)).color(JournalTheme.INK_DIM);
                g.add(metres).at(named ? giver.width(font) + 8 : 0, y);
            }
            y += 14;
        }
        if (e.endsAt().isPresent()) {
            clockOf = e;
            clock = TextNode.of(QuestTrackerHud.clock(e)).color(JournalTheme.INK_DIM);
            g.add(clock).at(0, y);
            y += 13;
        }
        if (e.status() == Status.FAILED) {
            g.add(cross(RED)).at(1, y);
            g.add(TextNode.of(Component.translatable("npcs_ld.journal.failed")).color(RED)).at(13, y);
            y += 14;
        }
        if (e.status() == Status.AVAILABLE) {
            TextNode talk = TextNode.of(Component.translatable("npcs_ld.journal.available")).maxWidth((int) width).color(JournalTheme.INK_MID);
            g.add(talk).at(0, y);
            y += talk.height(font) + 5;
        }
        if (e.status() == Status.READY) {
            g.add(QuestTrackerHud.tick(JournalTheme.GREEN)).at(1, y);
            TextNode ready = TextNode.of(Component.translatable("npcs_ld.journal.ready")).maxWidth((int) width - 14).color(JournalTheme.GREEN);
            g.add(ready).at(13, y);
            y += ready.height(font) + 5;
        }
        for (JournalEntry.Objective o : e.objectives()) y = objective(g, font, o, width, y);
        if (!e.objectives().isEmpty()) y += 4;
        y = rewards(g, font, e.rewards(), e.notes(), e.status() == Status.COMPLETED ? "npcs_ld.journal.rewarded" : "npcs_ld.journal.rewards", 0, width, y);
        y = recipients(g, font, e, width, y);
        if (!e.description().getString().isEmpty()) {
            TextNode words = TextNode.of(e.description()).maxWidth((int) width).lineSpacing(1).color(JournalTheme.INK_MID);
            g.add(words).at(0, y);
            y += words.height(font) + 8;
        }
        g.add(Shapes.rect(0, y, 1, 4).fill(0)); // room under the last line when it scrolls
        return g;
    }

    /** Item cards, and beside them (or under them, when there is no room) what else the quest gives. */
    private static float rewards(CanvasGroup g, Font font, List<ItemStack> items, List<Component> notes, @Nullable String heading,
                                 float from, float width, float y) {
        if (items.isEmpty() && notes.isEmpty()) return y;
        if (heading != null) {
            g.add(TextNode.of(Component.translatable(heading)).color(JournalTheme.INK)).at(from, y);
            y += 12;
        }
        float x = from;
        for (ItemStack stack : items) {
            if (x + CARD > width) {
                x = from;
                y += CARD + 2;
            }
            g.add(RoundedBox.of(x, y, CARD, CARD).radius(2).fill(0x24533817).border(0x60533817, 1));
            g.add(ItemStackNode.of(stack, x + 3, y + 3));
            x += CARD + 3;
        }
        float beside = x + 5, widest = 0;
        for (Component line : notes) widest = Math.max(widest, font.width(line) + 9);
        boolean fits = x > from && beside + widest <= width && notes.size() * 11 <= CARD + 2;
        float left = fits ? beside : from;
        float noteY = fits ? y + (CARD - notes.size() * 11) / 2 + 1 : x > from ? y + CARD + 4 : y;
        for (Component line : notes) {
            TextNode note = TextNode.of(line).maxWidth((int) (width - left) - 9).color(JournalTheme.INK_MID);
            g.add(Shapes.circle(left + 3, noteY + 4, 1.4f).fill(JournalTheme.GOLD));
            g.add(note).at(left + 9, noteY);
            noteY += note.height(font) + 2;
        }
        return Math.max(noteY, x > from ? y + CARD : y) + 7;
    }

    /** Whom it can be handed to, one box each: how far, whom it pleases and offends, what it brings. */
    private float recipients(CanvasGroup g, Font font, JournalEntry e, float width, float y) {
        if (e.recipients().isEmpty()) return y;
        TextNode heading = TextNode.of(Component.translatable(e.recipients().size() > 1 ? "npcs_ld.journal.recipients" : "npcs_ld.journal.recipient"))
                .maxWidth((int) width).color(JournalTheme.INK);
        g.add(heading).at(0, y);
        y += heading.height(font) + 4;
        for (JournalEntry.Recipient r : e.recipients()) {
            CanvasGroup box = new CanvasGroup();
            float in = 6, h = 5;
            Component far = r.at().map(p -> QuestTrackerHud.distance(ClientJournal.way(p))).orElse(Component.empty());
            TextNode name = TextNode.of(r.name()).maxWidth((int) (width - in * 2 - 70)).color(JournalTheme.GOLD);
            box.add(name).at(in, h);
            TextNode metres = TextNode.of(far).align(TextNode.Align.RIGHT).color(JournalTheme.INK_DIM);
            box.add(metres).at(width - in, h);
            r.at().ifPresent(p -> ways.put(metres, p));
            h += name.height(font) + 3;
            for (JournalEntry.Effect f : r.effects()) {
                int color = f.up() ? JournalTheme.GREEN : RED;
                TextNode who = TextNode.of(f.who()).maxWidth((int) (width - in * 2 - 44)).color(color);
                box.add(TextNode.of(Component.literal(f.up() ? "▲" : "▼")).color(color)).at(in, h);
                box.add(who).at(in + 11, h);
                if (f.amount() != 0) {
                    box.add(TextNode.of(Component.literal((f.up() ? "+" : "") + f.amount())).align(TextNode.Align.RIGHT).color(color)).at(width - in, h);
                }
                h += who.height(font) + 2;
            }
            if (!r.rewards().isEmpty() || !r.notes().isEmpty()) h = rewards(box, font, r.rewards(), r.notes(), null, in, width - in, h + 2) - 4;
            h += 2;
            g.add(RoundedBox.of(0, y, width, h).radius(3).fill(JournalTheme.ROW).border(JournalTheme.HAIR, 1));
            g.add(box).at(0, y);
            y += h + 5;
        }
        return y + 3;
    }

    private static float objective(CanvasGroup g, Font font, JournalEntry.Objective o, float width, float y) {
        g.add(o.done() ? QuestTrackerHud.tick(JournalTheme.GREEN) : Shapes.circle(4, 4, 2).fill(JournalTheme.GOLD)).at(1, y);
        Component count = o.counted() ? Component.literal(o.current() + " / " + o.amount()) : Component.empty();
        float right = o.counted() ? font.width(count) + 8 : 0;
        TextNode text = TextNode.of(o.text()).maxWidth((int) (width - 13 - right)).color(o.done() ? JournalTheme.INK_DIM : JournalTheme.INK);
        g.add(text).at(13, y);
        if (o.counted()) g.add(TextNode.of(count).align(TextNode.Align.RIGHT).color(o.done() ? JournalTheme.GREEN : JournalTheme.GOLD)).at(width, y);
        y += text.height(font) + 1;
        if (o.counted() && !o.done()) {
            g.add(RoundedBox.of(13, y, width - 13, 3).radius(1.5f).fill(0x30533817));
            g.add(RoundedBox.of(13, y, (width - 13) * Mth.clamp(o.current() / (float) o.amount(), 0, 1), 3).radius(1.5f).fill(JournalTheme.GOLD));
            y += 5;
        }
        if (!o.done() && !o.note().getString().isEmpty()) {
            TextNode note = TextNode.of(o.note()).maxWidth((int) width - 13).color(JournalTheme.INK_DIM);
            g.add(note).at(13, y);
            y += note.height(font) + 1;
        }
        return y + 3;
    }

    // ---------------------------------------------------------------- settings

    private static final float SETTINGS_W = 292, SETTINGS_H = 348;

    private void settings(VectorCanvas c) {
        JournalPrefs.Data prefs = JournalPrefs.get();
        Settings all = new Settings()
                .add(Option.choice(Component.translatable("npcs_ld.journal.show"), List.of(JournalPrefs.Show.values()), prefs.show,
                        s -> named("show", s), JournalPrefs::show).segmented(false)
                        .hint(NpcsLdKeys.TOGGLE_TRACKER.isUnbound()
                                ? Component.translatable("npcs_ld.journal.show.hint.unbound")
                                : Component.translatable("npcs_ld.journal.show.hint", JournalKeys.name(NpcsLdKeys.TOGGLE_TRACKER))))
                .add(Option.choice(Component.translatable("npcs_ld.journal.side"), List.of(JournalPrefs.Side.values()), prefs.side,
                        s -> named("side", s), s -> { prefs.side = s; JournalPrefs.changed(); fit(); }).segmented(true))
                .add(slider("quests", "", 1, JournalPrefs.QUESTS_MAX, 1, prefs.quests, v -> prefs.quests = v))
                .add(slider("top", 0, 70, prefs.top, v -> prefs.top = v))
                .add(slider("size", 60, 160, prefs.size, v -> prefs.size = v))
                .add(slider("backdrop", 0, 100, prefs.backdrop, v -> prefs.backdrop = v))
                .add(Option.toggle(Component.translatable("npcs_ld.journal.marks"), prefs.marks, v -> { prefs.marks = v; JournalPrefs.changed(); }))
                .add(Option.toggle(Component.translatable("npcs_ld.journal.notices"), prefs.notices, v -> { prefs.notices = v; JournalPrefs.changed(); }));
        SettingsView view = new SettingsView(all, w - 28).controlWidth(118).searchable(false).scroll(false);
        CanvasGroup g = c.add(new CanvasGroup());
        g.add(view).at(14, 30); // on the canvas before it is measured: the theme comes from there
        view.layoutIn(w - 28, 400);
        float h = Math.min(this.h, view.height() + 62);
        if (h < view.height() + 62) {
            g.remove(view);
            view.at(0, 0);
            g.add(new ScrollPanel(w - 20, h - 62, view)).barWidth(4).at(14, 30);
        }
        g.at(0, (this.h - h) / 2);
        g.add(0, JournalTheme.panel(w, h));
        g.add(TextNode.of(Component.translatable("npcs_ld.journal.settings")).scale(1.2f).color(JournalTheme.INK)).at(14, 13);
        g.add(new Button(90, Component.translatable("npcs_ld.journal.reset"), () -> {
            JournalPrefs.reset();
            fit();
            rebuild();
        })).at(w / 2 - 94, h - 26);
        g.add(new Button(90, Component.translatable("npcs_ld.journal.back"), this::onClose)).at(w / 2 + 4, h - 26);
    }

    private static Component named(String what, Enum<?> value) {
        return Component.translatable("npcs_ld.journal." + what + "." + value.name().toLowerCase(java.util.Locale.ROOT));
    }

    /** The percent stands beside the slider, where the knob can't cover it. */
    private static Option<?, ?> slider(String what, int min, int max, int value, java.util.function.IntConsumer set) { return slider(what, "%", min, max, 5, value, set); }

    private static Option<?, ?> slider(String what, String unit, int min, int max, int step, int value, java.util.function.IntConsumer set) {
        return Option.custom(Component.translatable("npcs_ld.journal." + what), width -> {
            CanvasGroup g = new CanvasGroup();
            TextNode percent = TextNode.of(value + unit).align(TextNode.Align.RIGHT).color(JournalTheme.INK_MID);
            Slider slider = new Slider(width - 32, min, max, step, value, v -> {
                int now = (int) Math.round(v);
                set.accept(now);
                percent.text(Component.literal(now + unit));
                JournalPrefs.touched();
            }).formatter(v -> Component.empty()).onRelease(JournalPrefs::changed).wheelNeedsFocus(true);
            g.add(slider);
            g.add(percent).at(width, 4);
            return g;
        });
    }
}
