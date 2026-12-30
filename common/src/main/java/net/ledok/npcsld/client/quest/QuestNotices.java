package net.ledok.npcsld.client.quest;

import net.ledok.npcsld.client.DialogScreen;
import net.ledok.npcsld.network.JournalPayloads;
import net.ledok.npcsld.network.ReputationPayloads.Standing;
import net.ledok.npcsld.quest.JournalEntry;
import net.ledok.vectorlib.client.canvas.Anchor;
import net.ledok.vectorlib.client.canvas.CanvasNode;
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
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * What a quest came to, at the top of the screen for a few seconds: completed or failed, and who thinks better or worse of
 * the player for it. One at a time; what moves in the same moment is told together. Off with a tick in the journal's
 * settings.
 */
public final class QuestNotices {
    private static final float WIDTH = 230;
    private static final long STAY_MS = 4_500, MORE_MS = 700;
    private static final int GOLD = 0xFFFFD166, TEXT = 0xFFF4ECD8, DIM = 0xFFCDBFA3, GREEN = 0xFF8FE070, RED = 0xFFF08A78;
    /** A burst of commands must not keep the screen busy for minutes. */
    private static final int QUEUE_MAX = 6;

    private record Line(String sign, Component text, Component right, int color) {}

    private static final class Notice {
        @Nullable Component heading;
        int color = GOLD;
        @Nullable Component title;
        @Nullable Component text;
        ItemStack icon = ItemStack.EMPTY;
        final List<Line> standings = new ArrayList<>();
        final long bornMs = System.currentTimeMillis();
        long until;
    }

    private static final Deque<Notice> QUEUE = new ArrayDeque<>();
    private static @Nullable Notice shown;
    private static @Nullable VectorCanvas canvas;
    private static CanvasOverlay.@Nullable Handle handle;
    private static final List<CanvasNode> ITEMS = new ArrayList<>();
    private static final Motion.Presence PRESENCE = new Motion.Presence(240, 200);

    private QuestNotices() {}

    public static void handle(JournalPayloads.Notice payload) {
        if (!JournalPrefs.get().notices) return;
        Notice n = QUEUE.peekLast();
        // The reputation that came of it arrives a breath earlier or later: one event, one notice.
        if (n == null || n.heading != null || System.currentTimeMillis() - n.bornMs > MORE_MS) n = add();
        n.heading = Component.translatable(payload.completed() ? "npcs_ld.notice.completed" : "npcs_ld.notice.failed");
        n.color = payload.completed() ? GOLD : RED;
        n.title = payload.title();
        n.text = payload.text().getString().isBlank() ? null : payload.text();
        n.icon = payload.icon();
    }

    static void standing(@Nullable Standing before, Standing now) {
        if (!JournalPrefs.get().notices) return;
        Notice n = QUEUE.peekLast();
        if (n == null || System.currentTimeMillis() - n.bornMs > MORE_MS) n = add();
        boolean up = now.change() > 0;
        int level = now.levelAt(now.points()), was = now.levelAt(now.points() - now.change());
        Component right = level >= 0 && level != was ? now.levels().get(level).title()
                : now.numbers() ? Component.literal((up ? "+" : "") + now.change()) : Component.empty();
        n.standings.add(new Line(up ? "▲" : "▼", now.title(), right, up ? GREEN : RED));
    }

    private static Notice add() {
        Notice n = new Notice();
        while (QUEUE.size() >= QUEUE_MAX) QUEUE.removeFirst();
        QUEUE.addLast(n);
        return n;
    }

    /** Every frame, before the overlays draw. */
    public static void frame() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long ms = System.currentTimeMillis();
        boolean free = mc.screen == null || over(mc.screen);
        if (shown == null && free && !QUEUE.isEmpty() && ms - QUEUE.peekFirst().bornMs > 250) { // all that belongs to it is here by now
            shown = QUEUE.removeFirst();
            shown.until = ms + STAY_MS + 900L * shown.standings.size();
            build(mc.font, shown);
        }
        PRESENCE.set(shown != null && ms < shown.until && free);
        if (canvas == null) return;
        float part = PRESENCE.value();
        if (handle == null) handle = CanvasOverlay.show(canvas, placement(1)).overScreens(QuestNotices::over);
        handle.placement(placement(part)).visible(part > 0.02f && !mc.options.hideGui);
        canvas.opacity(part);
        ITEMS.forEach(i -> i.visible(part > 0.6f));
        if (shown != null && ms >= shown.until && part <= 0.02f) {
            shown = null;
            handle.hide();
            handle = null;
            canvas = null;
        }
    }

    /** A conversation is where most quests end, so it is told over it too. */
    private static boolean over(net.minecraft.client.gui.screens.Screen s) {
        return s instanceof DialogScreen || s instanceof ChatScreen;
    }

    private static Placement.Screen placement(float part) {
        float s = QuestTrackerHud.scale() * 1.1f;
        return new Placement.Screen(Anchor.TOP_CENTER, 0, 10 - (1 - part) * 14 * s, Anchor.TOP_CENTER, s);
    }

    private static void build(Font font, Notice n) {
        canvas = VectorCanvas.create(WIDTH, 10);
        ITEMS.clear();
        float y = 7, x = 12;
        List<CanvasNode> nodes = new ArrayList<>();
        if (n.heading != null) {
            if (!n.icon.isEmpty()) {
                ItemStackNode icon = ItemStackNode.of(n.icon, 10, y + 2, 18).decorations(false);
                ITEMS.add(icon);
                nodes.add(icon);
                x = 36;
            }
            nodes.add(TextNode.of(n.heading).maxWidth((int) (WIDTH - x - 10)).ellipsis(true).color(n.color).shadow(true).at(x, y));
            y += 11;
            TextNode title = TextNode.of(n.title).maxWidth((int) (WIDTH - x - 10)).color(TEXT).shadow(true).at(x, y);
            nodes.add(title);
            y += title.height(font) + 3;
            if (n.text != null) {
                TextNode text = TextNode.of(n.text).maxWidth((int) (WIDTH - x - 10)).color(DIM).shadow(true).at(x, y);
                nodes.add(text);
                y += text.height(font) + 3;
            }
            y = Math.max(y, n.icon.isEmpty() ? 0 : 30);
            if (!n.standings.isEmpty()) {
                nodes.add(Shapes.rect(x, y, WIDTH - x - 12, 1).fill(0x40FFFFFF));
                y += 5;
            }
        }
        for (Line l : n.standings) {
            int right = font.width(l.right);
            nodes.add(TextNode.of(Component.literal(l.sign)).color(l.color).shadow(true).at(x, y));
            nodes.add(TextNode.of(l.text).maxWidth((int) (WIDTH - x - 32 - right)).ellipsis(true).color(TEXT).shadow(true).at(x + 11, y));
            nodes.add(TextNode.of(l.right).align(TextNode.Align.RIGHT).color(l.color).shadow(true).at(WIDTH - 12, y));
            y += 11;
        }
        y += 4;
        canvas.size(WIDTH, y);
        canvas.add(RoundedBox.of(0, 0, WIDTH, y).radius(3).fill(0xD0120C08).border(0x80000000 | n.color & 0xFFFFFF, 1));
        nodes.forEach(canvas::add);
    }

    static void clear() {
        QUEUE.clear();
        shown = null;
        if (handle != null) handle.hide();
        handle = null;
        canvas = null;
        ITEMS.clear();
        PRESENCE.snap(false);
    }
}
