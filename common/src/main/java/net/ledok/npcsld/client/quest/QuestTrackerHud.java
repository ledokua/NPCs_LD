package net.ledok.npcsld.client.quest;

import net.ledok.npcsld.client.NpcsLdKeys;
import net.ledok.npcsld.quest.JournalEntry;
import net.ledok.vectorlib.client.canvas.Anchor;
import net.ledok.vectorlib.client.canvas.Animation;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.CanvasNode;
import net.ledok.vectorlib.client.canvas.Easing;
import net.ledok.vectorlib.client.canvas.ItemStackNode;
import net.ledok.vectorlib.client.canvas.Motion;
import net.ledok.vectorlib.client.canvas.RoundedBox;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.presentation.CanvasOverlay;
import net.ledok.vectorlib.client.presentation.Placement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The quests under way at the edge of the screen: what is left to do, how much of it, and the way to whoever waits.
 * It never takes input. Which quests it lists and when is the player's choice ({@link JournalPrefs}): always, only for
 * a while after something moved, or not at all.
 */
public final class QuestTrackerHud {
    /** The panel's width in list units; one unit is a font pixel. */
    private static final float WIDTH = 176;
    /** How long a change keeps a quest up when the list only shows changes, and how long its line glows. */
    private static final long TAKEN_MS = 14_000, MOVED_MS = 7_000, GLOW_MS = 1_400;
    /** Chat lines the list keeps clear of when it stands on the chat's side. */
    private static final int CHAT_LINES = 6;
    /** The keys are named under the list for the first few quests ever taken. */
    static final int HINTS = 3;

    private static final int GOLD = 0xFFFFD166, TEXT = 0xFFF4ECD8, DIM = 0xFFB9AD95, GREEN = 0xFF8FE070, RED = 0xFFF08A78;

    /** What a frame changes without a rebuild: how far it is and which way. */
    private record Live(JournalEntry.Place place, TextNode metres, CanvasNode arrow, float right) {}

    /** Everything the drawn list depends on; an equal key keeps the canvas. */
    private record Key(int journal, int prefs, List<String> quests, boolean hint, int room, Object language, boolean sample) {}

    /** What is listed, found out once a tick and whenever the journal or the player's choices change, not every frame. */
    private record Listed(long tick, int journal, int prefs, boolean sample, List<JournalEntry> quests, List<String> ids, boolean hint) {}

    private static @Nullable Listed listed;
    private static @Nullable VectorCanvas canvas;
    private static CanvasOverlay.@Nullable Handle handle;
    private static @Nullable Key built;
    private static final List<Live> LIVE = new ArrayList<>();
    /** The clocks of quests that can run out. */
    private static final Map<TextNode, JournalEntry> CLOCKS = new HashMap<>();
    private static final List<CanvasNode> ITEMS = new ArrayList<>();
    /** Bars slide on from where they stood. */
    private static final Map<String, Float> BARS = new HashMap<>();
    private static final Motion.Presence PRESENCE = new Motion.Presence(220, 160);

    private QuestTrackerHud() {}

    static void clear() {
        if (handle != null) handle.hide();
        handle = null;
        canvas = null;
        built = null;
        listed = null;
        LIVE.clear();
        CLOCKS.clear();
        ITEMS.clear();
        BARS.clear();
        PRESENCE.snap(false);
    }

    /** The quests listed now, those ready to be handed in first. */
    static List<JournalEntry> listed(List<JournalEntry> all, JournalPrefs.Show show, long ms) {
        List<JournalEntry> out = new ArrayList<>();
        if (show == JournalPrefs.Show.HIDDEN) return out;
        for (JournalEntry e : all) {
            if (!e.status().taken() || !JournalPrefs.pinned(e.id())) continue;
            if (show == JournalPrefs.Show.CHANGES) {
                ClientJournal.Change c = ClientJournal.change(e.id());
                if (c == null || ms - c.atMs() > (c.quest() || e.status() == JournalEntry.Status.READY ? TAKEN_MS : MOVED_MS)) continue;
            }
            out.add(e);
        }
        out.sort(java.util.Comparator.comparing(JournalEntry::status));
        return out;
    }

    /** Every frame, before the overlays draw. */
    public static void frame() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        boolean sample = mc.screen instanceof QuestJournalScreen j && j.settingsOpen();
        long ms = System.currentTimeMillis();
        Listed now = listed(sample, ms);
        // Another screen has its own things at the edges, an open chat its lines, and a blocking dialog its own words.
        boolean free = mc.screen == null || sample;
        boolean want = !now.quests.isEmpty() && free && !mc.getDebugOverlay().showDebugScreen();
        PRESENCE.set(want);
        if (want) {
            int room = room();
            Key key = new Key(now.journal, now.prefs, now.ids, now.hint, room,
                    net.minecraft.locale.Language.getInstance(), sample);
            if (!key.equals(built)) {
                built = key;
                build(mc.font, now.quests, now.hint, room, ms);
            }
        }
        if (canvas == null) return;
        float shown = PRESENCE.value();
        if (handle == null) {
            handle = CanvasOverlay.show(canvas, placement(1));
            handle.overScreens(s -> s instanceof QuestJournalScreen j && j.settingsOpen());
        }
        // The overlay library drops every handle on a disconnect; a new session shows a new one.
        handle.placement(placement(shown)).visible(shown > 0.02f && !mc.options.hideGui);
        canvas.opacity(shown);
        ITEMS.forEach(i -> i.visible(shown > 0.6f)); // items ignore opacity
        if (shown > 0.02f) follow();
    }

    private static Listed listed(boolean sample, long ms) {
        long tick = ms / 50;
        Listed was = listed;
        if (was != null && was.tick == tick && was.sample == sample && was.journal == ClientJournal.version() && was.prefs == JournalPrefs.version()) return was;
        List<JournalEntry> quests = listed(ClientJournal.all(), sample ? JournalPrefs.Show.ALWAYS : JournalPrefs.get().show, ms);
        if (sample && quests.isEmpty()) quests = List.of(sampleQuest());
        boolean hint = !sample && JournalPrefs.get().hints <= HINTS && quests.stream().map(e -> ClientJournal.change(e.id()))
                .anyMatch(c -> c != null && c.quest() && ms - c.atMs() < TAKEN_MS);
        return listed = new Listed(tick, ClientJournal.version(), JournalPrefs.version(), sample, quests, quests.stream().map(e -> e.id().toString()).toList(), hint);
    }

    /** How wide the list is on the screen, in GUI units. */
    static float width() { return WIDTH * scale(); }

    /** One unit is a whole number of the window's own pixels (times the player's size), so the text stays sharp. */
    static float scale() {
        var window = Minecraft.getInstance().getWindow();
        int pixels = Math.max(2, Math.round(window.getHeight() / 540f));
        return (float) (pixels * JournalPrefs.get().size / 100.0 / window.getGuiScale());
    }

    private static float top() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight() * JournalPrefs.get().top / 100f;
    }

    /** List units from the list's top down to the chat's last lines, or to the hotbar on the other side. */
    private static int room() {
        Minecraft mc = Minecraft.getInstance();
        double bottom = mc.getWindow().getGuiScaledHeight() - 40;
        if (JournalPrefs.get().side == JournalPrefs.Side.LEFT) bottom -= CHAT_LINES * 9 * mc.options.chatScale().get();
        return Math.max(60, (int) ((bottom - top()) / scale()));
    }

    private static Placement.Screen placement(float shown) {
        var window = Minecraft.getInstance().getWindow();
        boolean left = JournalPrefs.get().side == JournalPrefs.Side.LEFT;
        float s = scale();
        float y = top();
        // Kept on the screen whatever the height is set to.
        y = Math.max(2, Math.min(y, window.getGuiScaledHeight() - canvas.height() * s - 2));
        float away = (1 - shown) * 18 * s;
        Anchor corner = left ? Anchor.TOP_LEFT : Anchor.TOP_RIGHT;
        return new Placement.Screen(corner, left ? -away : away, y, corner, s);
    }

    private static void follow() {
        for (Live l : LIVE) {
            ClientJournal.Way way = ClientJournal.way(l.place);
            boolean turn = way != null && way.metres() > 4;
            l.arrow.visible(turn);
            if (turn) l.arrow.transform.rotation = way.turn();
            Component text = distance(way);
            if (!text.equals(l.metres.text())) l.metres.text(text);
        }
        CLOCKS.forEach((node, e) -> {
            Component text = clock(e);
            if (!text.equals(node.text())) node.text(text).color(hurry(e) ? RED : DIM);
        });
    }

    /** "4:32 left"; empty for a quest without a deadline. */
    static Component clock(JournalEntry e) {
        var level = Minecraft.getInstance().level;
        long left = level == null ? -1 : e.left(level.getGameTime());
        if (left < 0) return Component.empty();
        long s = (left + 19) / 20;
        String time = s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
        return Component.translatable("npcs_ld.journal.left", time);
    }

    /** Within the last minute. */
    static boolean hurry(JournalEntry e) {
        var level = Minecraft.getInstance().level;
        return level != null && e.endsAt().isPresent() && e.left(level.getGameTime()) <= 1200;
    }

    /** "128 m", "nearby", "in another dimension"; empty when the place isn't known. */
    static Component distance(ClientJournal.@Nullable Way way) {
        if (way == null) return Component.empty();
        if (way.metres() < 0) return Component.translatable("npcs_ld.journal.elsewhere");
        return way.metres() <= 4 ? Component.translatable("npcs_ld.journal.here") : Component.translatable("npcs_ld.journal.metres", way.metres());
    }

    // ---------------------------------------------------------------- building

    /**
     * How much is said, from everything down to the bare minimum; the first that fits the room is drawn.
     *
     * @param notes how many of the quests keep the dim lines under their objectives
     * @param whole how many keep all their objectives; the rest name only the next one
     */
    record Detail(int quests, int notes, int whole) {}

    /** For so many quests at most; the others wait in the journal, which the last line says. */
    static List<Detail> details(int most) {
        List<Detail> out = new ArrayList<>(List.of(new Detail(most, most, most), new Detail(most, 1, most), new Detail(most, 0, most), new Detail(most, 0, 1)));
        for (int n = most - 1; n > 1; n--) out.add(new Detail(n, 0, 1));
        out.add(new Detail(1, 1, 1));
        out.add(new Detail(1, 0, 1));
        return out;
    }

    private static void build(Font font, List<JournalEntry> quests, boolean hint, int room, long ms) {
        if (canvas == null) canvas = VectorCanvas.create(WIDTH, 10);
        CanvasGroup body = null;
        float y = 0;
        for (Detail detail : details(JournalPrefs.get().quests)) {
            LIVE.clear();
            CLOCKS.clear();
            ITEMS.clear();
            canvas.clear();
            body = new CanvasGroup();
            y = 6;
            int shown = Math.min(detail.quests, quests.size());
            for (int i = 0; i < shown; i++) {
                if (i > 0) y += 6;
                y = quest(body, font, quests.get(i), i < detail.notes, i < detail.whole, y, ms);
            }
            if (quests.size() > shown) {
                y += 4;
                body.add(TextNode.of(Component.translatable("npcs_ld.journal.more", quests.size() - shown)).color(DIM).shadow(true).at(8, y));
                y += 10;
            }
            if (hint) y = hint(body, font, y + 4);
            y += 5;
            if (y <= room) break;
        }
        boolean left = JournalPrefs.get().side == JournalPrefs.Side.LEFT;
        int dark = JournalPrefs.get().backdrop * 255 / 100 << 24 | 0x120C08;
        int clear = (JournalPrefs.get().backdrop * 255 / 100) / 6 << 24 | 0x120C08;
        canvas.size(WIDTH, y);
        canvas.add(RoundedBox.of(0, 0, WIDTH, y).horizontalGradient(left ? dark : clear, left ? clear : dark));
        canvas.add(body);
    }

    private static float quest(CanvasGroup g, Font font, JournalEntry e, boolean notes, boolean whole, float y, long ms) {
        ClientJournal.Change change = ClientJournal.change(e.id());
        float glow = change == null ? 0 : 1 - (ms - change.atMs()) / (float) GLOW_MS;
        float x = 8;
        if (!e.category().icon().isEmpty()) {
            ITEMS.add(g.add(ItemStackNode.of(e.category().icon(), 6, y - 2, 11).decorations(false)));
            x = 20;
        }
        TextNode title = TextNode.of(e.title()).maxWidth((int) (WIDTH - x - 8)).color(GOLD).shadow(true).at(x, y);
        float height = title.height(font);
        if (change != null && change.quest()) glow(g, y, height, glow);
        g.add(title);
        y += height + 3;
        if (e.endsAt().isPresent()) {
            TextNode clock = g.add(TextNode.of(clock(e)).color(hurry(e) ? RED : DIM).shadow(true).at(20, y));
            CLOCKS.put(clock, e);
            y += 11;
        }
        boolean ready = e.status() == JournalEntry.Status.READY;
        if (ready) {
            TextNode done = TextNode.of(Component.translatable("npcs_ld.journal.ready")).maxWidth((int) (WIDTH - 28)).color(GREEN).shadow(true).at(20, y);
            glow(g, y, done.height(font), glow);
            g.add(tick(GREEN)).at(9, y);
            g.add(done);
            y += done.height(font) + 2;
        } else {
            for (int i = 0; i < e.objectives().size(); i++) {
                if (!whole && e.objectives().get(i).done()) continue;
                y = objective(g, font, e, i, notes, change != null && change.objectives().contains(i) ? glow : 0, y);
                if (!whole) break;
            }
        }
        JournalEntry.Place place = e.target().or(() -> ready ? e.giverAt() : java.util.Optional.empty()).orElse(null);
        if (place != null || ready && !e.giver().getString().isEmpty()) y = way(g, font, e, place, ready, y);
        return y;
    }

    private static float objective(CanvasGroup g, Font font, JournalEntry e, int i, boolean notes, float glow, float y) {
        JournalEntry.Objective o = e.objectives().get(i);
        if (o.done()) { // one dim line: it matters only that it is behind
            g.add(tick(0xFF7FB069)).at(9, y);
            g.add(TextNode.of(o.text()).maxWidth((int) WIDTH - 28).ellipsis(true).color(0xFF9DB58C).shadow(true).at(20, y));
            glow(g, y, 9, glow);
            return y + 11;
        }
        Component count = o.counted() ? Component.literal(o.current() + "/" + o.amount()) : Component.empty();
        float counted = o.counted() ? font.width(count) + 6 : 0;
        TextNode text = TextNode.of(o.text()).maxWidth((int) (WIDTH - 28 - counted)).color(TEXT).shadow(true).at(20, y);
        float height = text.height(font);
        glow(g, y, height + (o.counted() ? 5 : 0), glow);
        g.add(Shapes.circle(13, y + 3.5f, 1.6f).fill(GOLD));
        g.add(text);
        y += height + 1;
        if (o.counted()) {
            g.add(TextNode.of(count).align(TextNode.Align.RIGHT).color(GOLD).shadow(true).at(WIDTH - 8, y - height - 1));
            float width = WIDTH - 28, part = Mth.clamp(o.current() / (float) o.amount(), 0, 1);
            g.add(RoundedBox.of(20, y, width, 2).radius(1).fill(0x60000000));
            RoundedBox fill = g.add(RoundedBox.of(20, y, 0, 2).radius(1).fill(GOLD));
            Float from = BARS.put(e.id() + "#" + i, part);
            canvas.animate(Animation.between(from == null ? part : from, part, 420, Easing.OUT_CUBIC, v -> fill.size(width * v, 2)));
            y += 5;
        }
        if (notes && !o.note().getString().isEmpty()) {
            TextNode note = TextNode.of(o.note()).maxWidth((int) WIDTH - 28).color(DIM).shadow(true).at(20, y);
            g.add(note);
            y += note.height(font) + 1;
        }
        return y + 1;
    }

    /** The arrow, whom to see, and how far it is. */
    private static float way(CanvasGroup g, Font font, JournalEntry e, JournalEntry.@Nullable Place place, boolean ready, float y) {
        int color = ready ? GREEN : DIM;
        CanvasNode arrow = g.add(Shapes.polygon(0, -4.5f, 3.4f, 3.6f, 0, 1.8f, -3.4f, 3.6f).fill(color)).at(13, y + 4);
        arrow.visible(false);
        TextNode metres = TextNode.of(Component.empty()).align(TextNode.Align.RIGHT).color(GOLD).shadow(true).at(WIDTH - 8, y);
        Component distance = place == null ? Component.empty() : distance(ClientJournal.way(place));
        metres.text(distance);
        g.add(TextNode.of(e.giver()).maxWidth((int) Math.max(40, WIDTH - 34 - font.width(distance))).ellipsis(true).color(color).shadow(true).at(20, y));
        g.add(metres);
        if (place != null) LIVE.add(new Live(place, metres, arrow, WIDTH - 8));
        return y + 11;
    }

    private static float hint(CanvasGroup g, Font font, float y) {
        Component journal = JournalKeys.name(NpcsLdKeys.JOURNAL);
        Component text = NpcsLdKeys.JOURNAL.isUnbound() ? Component.translatable("npcs_ld.journal.hint.unbound", "/npcs_ld journal")
                : NpcsLdKeys.TOGGLE_TRACKER.isUnbound() ? Component.translatable("npcs_ld.journal.hint", journal)
                : Component.translatable("npcs_ld.journal.hint.both", journal, JournalKeys.name(NpcsLdKeys.TOGGLE_TRACKER));
        TextNode node = TextNode.of(text).maxWidth((int) (WIDTH - 16)).color(DIM).shadow(true).at(8, y);
        g.add(node);
        return y + node.height(font);
    }

    private static void glow(CanvasGroup g, float y, float height, float left) {
        if (left <= 0) return;
        boolean onLeft = JournalPrefs.get().side == JournalPrefs.Side.LEFT;
        RoundedBox box = g.add(RoundedBox.of(2, y - 2, WIDTH - 4, height + 3).horizontalGradient(onLeft ? 0xFFFFC94A : 0x10FFC94A, onLeft ? 0x10FFC94A : 0xFFFFC94A));
        canvas.animate(Animation.fade(box, 0.6f * left, 0, (long) (GLOW_MS * left)));
    }

    static CanvasNode tick(int color) {
        return Shapes.polyline(net.ledok.vectorlib.client.canvas.Stroke.of(color, 1.6f), 0.6f, 4, 3, 6.4f, 7.4f, 1);
    }

    /** Something to look at while the settings are open and no quest is under way. */
    private static JournalEntry sampleQuest() {
        return JournalEntry.of(net.ledok.npcsld.NpcsLd.id("sample"), new JournalEntry.Category("sample", Component.empty(),
                        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WRITABLE_BOOK)),
                        Component.translatable("npcs_ld.journal.sample"), JournalEntry.Status.ACTIVE)
                .objective(Component.translatable("npcs_ld.journal.sample.done"), 1, 1)
                .objective(Component.translatable("npcs_ld.journal.sample.task"), 3, 8).build();
    }
}
