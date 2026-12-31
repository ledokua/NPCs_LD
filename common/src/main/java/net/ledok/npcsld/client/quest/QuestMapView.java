package net.ledok.npcsld.client.quest;

import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.CanvasNode;
import net.ledok.vectorlib.client.canvas.CanvasRenderContext;
import net.ledok.vectorlib.client.canvas.ItemStackNode;
import net.ledok.vectorlib.client.canvas.Path2D;
import net.ledok.vectorlib.client.canvas.RoundedBox;
import net.ledok.vectorlib.client.canvas.ShapeNode;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.widget.UiSounds;
import net.ledok.vectorlib.client.canvas.widget.Widget;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Quests as cards joined by lines, to be dragged about and zoomed: the journal's map and the editor's are both this,
 * each with a {@link Look} of its own. Where {@link Listener#link} is heeded, dragging from one card to another asks
 * for a link between them.
 */
public final class QuestMapView extends Widget {
    public static final float CARD_W = 108, CARD_H = 56, STEP_X = 136, STEP_Y = 70;
    private static final float HEAD = 12, MIN_ZOOM = 0.25f, MAX_ZOOM = 2;

    /**
     * @param head   the small line on top; {@code color} is its ground
     * @param line   what stands under the title; may be empty
     * @param edge   the color of the lower edge, for the quest's state
     * @param sign   drawn at the right of the head, or null
     * @param icon   in the lower right corner; may be empty
     * @param faded  not for the player yet, or in another branch
     */
    public record Card(String id, Component head, int color, Component title, Component line, int edge,
                       @Nullable CanvasNode sign, ItemStack icon, boolean faded, List<Component> tooltip) {
        /** The same as a way over to another branch. */
        public Card elsewhere(Component where, int ground) {
            return new Card(id, where, ground, title, Component.empty(), edge, sign, ItemStack.EMPTY, true, tooltip);
        }
    }

    /** @param ahead leads to a quest not reached yet: drawn fainter. {@code barred}: the two cannot go together */
    public record Link(String from, String to, boolean ahead, boolean barred) {}

    public record Look(int card, int border, int chosen, int ink, int dim, int wire, int faint, int barred) {}

    public interface Listener {
        void pick(String id);
        default void menu(String id, float rootX, float rootY) {}
        /** Whether dragging from card to card means anything here. */
        default boolean links() { return false; }
        default void link(String from, String to) {}
    }

    /** What part is looked at; kept by the screen, so that it outlives the widget. */
    public static final class Camera {
        private float x, y, zoom;
        /** Not looked at yet: the first frame chooses. */
        public void reset() { zoom = 0; }
    }

    private final Look look;
    private final Camera camera;
    private final Listener listener;
    private final Map<String, Card> cards = new LinkedHashMap<>();
    private final List<Link> links;
    private final Map<String, QuestMapLayout.Cell> cells;
    private final @Nullable String chosen;
    private final CanvasGroup world = new CanvasGroup();
    private final Map<String, CardWidget> widgets = new HashMap<>();
    /** The part that is seen, in the map's own units. */
    private float x0, y0, x1, y1;
    private boolean moving;
    private @Nullable String from;
    private float wireX, wireY;

    public QuestMapView(float width, float height, List<Card> cards, List<Link> links, @Nullable String chosen, Look look, Camera camera, Listener listener) {
        super(width, height);
        this.look = look;
        this.camera = camera;
        this.listener = listener;
        this.links = links;
        this.chosen = chosen;
        cards.forEach(c -> this.cards.put(c.id(), c));
        Map<String, List<String>> after = new LinkedHashMap<>();
        for (Card c : cards) after.put(c.id(), new ArrayList<>());
        for (Link l : links) if (!l.barred() && after.containsKey(l.to())) after.get(l.to()).add(l.from());
        cells = QuestMapLayout.of(after, Math.max(3, (int) (width / STEP_X)));
        world.add(new Wires());
        cells.forEach((id, cell) -> {
            CardWidget w = new CardWidget(this.cards.get(id));
            w.at(cell.column() * STEP_X, cell.row() * STEP_Y);
            widgets.put(id, w);
            world.add(w);
        });
    }

    @Override
    protected void rebuild() { add(world); }

    // ---------------------------------------------------------------- the camera

    /** All of it when it can still be read so, else its beginning, or the chosen quest in the middle. */
    private void look() {
        float w = 0, h = 0;
        for (QuestMapLayout.Cell c : cells.values()) {
            w = Math.max(w, c.column() * STEP_X + CARD_W);
            h = Math.max(h, c.row() * STEP_Y + CARD_H);
        }
        float all = Math.min((width - 16) / Math.max(1, w), (height - 16) / Math.max(1, h));
        camera.zoom = Mth.clamp(all, 0.8f, 1);
        QuestMapLayout.Cell on = chosen == null ? null : cells.get(chosen);
        camera.x = start(width, w * camera.zoom, on == null ? 0 : (on.column() * STEP_X + CARD_W / 2) * camera.zoom);
        camera.y = start(height, h * camera.zoom, on == null ? 0 : (on.row() * STEP_Y + CARD_H / 2) * camera.zoom);
    }

    private static float start(float view, float all, float middle) {
        return all <= view - 16 ? (view - all) / 2 : Mth.clamp(view / 2 - middle, view - all - 8, 8);
    }

    /** Everything at once, however small. */
    public void showAll() {
        float w = 1, h = 1;
        for (QuestMapLayout.Cell c : cells.values()) {
            w = Math.max(w, c.column() * STEP_X + CARD_W);
            h = Math.max(h, c.row() * STEP_Y + CARD_H);
        }
        camera.zoom = Mth.clamp(Math.min((width - 16) / w, (height - 16) / h), MIN_ZOOM, 1);
        camera.x = Math.max(8, (width - w * camera.zoom) / 2);
        camera.y = Math.max(8, (height - h * camera.zoom) / 2);
    }

    @Override
    protected void draw(CanvasRenderContext ctx) {
        if (camera.zoom == 0) look();
        world.transform.translate(camera.x, camera.y).scale(camera.zoom);
        x0 = -camera.x / camera.zoom;
        y0 = -camera.y / camera.zoom;
        x1 = x0 + width / camera.zoom;
        y1 = y0 + height / camera.zoom;
        widgets.values().forEach(w -> w.visible(w.transform.x < x1 && w.transform.x + CARD_W > x0 && w.transform.y < y1 && w.transform.y + CARD_H > y0));
        ctx.pushClip(bounds());
        super.draw(ctx);
        ctx.popClip();
    }

    @Override protected boolean clipsChildrenForPicking() { return true; }

    @Override
    public boolean onMouseDown(float x, float y, int button) {
        if (button > 2) return false;
        moving = true;
        return true;
    }

    @Override
    public void onMouseDrag(float x, float y, float dx, float dy, int button) {
        if (moving) move(dx, dy);
    }

    private void move(float dx, float dy) {
        camera.x += dx;
        camera.y += dy;
    }

    @Override public void onMouseUp(float x, float y, int button) { moving = false; }
    @Override public Cursor cursor() { return moving ? Cursor.MOVE : Cursor.DEFAULT; }

    @Override
    public boolean onScroll(float x, float y, double delta) {
        if (camera.zoom == 0) return true;
        float z = Mth.clamp(camera.zoom * (float) Math.pow(1.15, delta), MIN_ZOOM, MAX_ZOOM), f = z / camera.zoom;
        camera.x = x - (x - camera.x) * f;
        camera.y = y - (y - camera.y) * f;
        camera.zoom = z;
        return true;
    }

    private @Nullable String cardAt(float wx, float wy) {
        for (CardWidget w : widgets.values()) {
            if (wx >= w.transform.x && wx <= w.transform.x + CARD_W && wy >= w.transform.y && wy <= w.transform.y + CARD_H) return w.card.id();
        }
        return null;
    }

    // ---------------------------------------------------------------- a card

    private final class CardWidget extends Widget {
        private final Card card;
        private boolean pressed, dragged;
        private float far;

        CardWidget(Card card) {
            super(CARD_W, CARD_H);
            this.card = card;
            if (!card.tooltip().isEmpty()) tooltip(card.tooltip().toArray(Component[]::new));
        }

        @Override
        protected void rebuild() {
            boolean on = card.id().equals(chosen);
            add(RoundedBox.of(0, 0, width, height).radius(3).fill(look.card()).border(on || hovered ? look.chosen() : look.border(), on ? 1.5f : 1));
            add(RoundedBox.of(1, 1, width - 2, HEAD).radius(2).fill(card.color()));
            add(TextNode.of(card.head()).scale(0.7f).maxWidth((int) (width - 20)).ellipsis(true).color(look.ink())).at(5, 4);
            if (card.sign() != null) add(card.sign()).at(width - 13, 3);
            boolean icon = !card.icon().isEmpty();
            TextNode title = TextNode.of(card.title()).scale(0.9f).maxWidth((int) (width - 10)).color(card.faded() ? look.dim() : look.ink());
            var font = net.minecraft.client.Minecraft.getInstance().font;
            float h = title.height(font);
            if (h > 20) { // two lines are all there is room for
                title.ellipsis(true);
                h = title.height(font);
            }
            add(title).at(5, HEAD + 5);
            if (!card.line().getString().isEmpty() && h <= 20) {
                float y = HEAD + 5 + h + 3;
                TextNode line = TextNode.of(card.line()).scale(0.7f).maxWidth((int) (width - (icon ? 28 : 10))).color(look.dim());
                if (line.height(font) > height - y - 4) line.ellipsis(true);
                add(line).at(5, y);
            }
            if (icon) add(ItemStackNode.of(card.icon(), width - 19, height - 20, 14).stackTooltip(false));
            add(RoundedBox.of(1, height - 3, width - 2, 2).radius(1).fill(card.edge()));
            if (hovered && listener.links()) add(Shapes.circle(width, height / 2, 3.5f).fill(look.chosen()));
        }

        @Override
        public boolean onMouseDown(float x, float y, int button) {
            if (button == 1) {
                float[] root = localToRoot(x, y);
                listener.menu(card.id(), root[0], root[1]);
                return true;
            }
            pressed = button == 0;
            dragged = false;
            far = 0;
            return true;
        }

        @Override
        public void onMouseDrag(float x, float y, float dx, float dy, int button) {
            far += Math.abs(dx) + Math.abs(dy);
            if (!dragged && far * camera.zoom < 4) return;
            dragged = true;
            if (pressed && listener.links()) {
                from = card.id();
                wireX = transform.x + x;
                wireY = transform.y + y;
            } else move(dx * camera.zoom, dy * camera.zoom);
        }

        @Override
        public void onMouseUp(float x, float y, int button) {
            String of = from;
            from = null;
            if (of != null) {
                String to = cardAt(wireX, wireY);
                if (to != null && !to.equals(of)) listener.link(of, to);
            } else if (pressed && !dragged) {
                UiSounds.click();
                listener.pick(card.id());
            }
            pressed = false;
        }

        @Override public Cursor cursor() { return Cursor.HAND; }
    }

    // ---------------------------------------------------------------- the lines

    /** Under the cards: from the right side of one to the left side of the next. */
    private final class Wires extends CanvasNode {
        /** One link as it is drawn, and the room it takes. The cards stand still, so it is made once. */
        private record Wire(List<ShapeNode> shapes, float x0, float y0, float x1, float y1) {}

        private @Nullable List<Wire> wires;

        Wires() { pickable(false); }

        private List<Wire> wires() {
            List<Wire> out = new ArrayList<>();
            for (Link l : links) {
                CardWidget a = widgets.get(l.from()), b = widgets.get(l.to());
                if (a == null || b == null) continue;
                out.add(l.barred() ? between(a, b)
                        : line(a.transform.x + CARD_W, a.transform.y + CARD_H / 2, b.transform.x, b.transform.y + CARD_H / 2, l.ahead() ? look.faint() : look.wire()));
            }
            return out;
        }

        @Override
        protected void draw(CanvasRenderContext ctx) {
            if (wires == null) wires = wires();
            for (Wire w : wires) if (w.x0 < x1 && w.x1 > x0 && w.y0 < y1 && w.y1 > y0) w.shapes.forEach(s -> s.render(ctx));
            CardWidget a = from == null ? null : widgets.get(from);
            if (a != null) line(a.transform.x + CARD_W, a.transform.y + CARD_H / 2, wireX, wireY, look.chosen()).shapes.forEach(s -> s.render(ctx));
        }

        private Wire line(float ax, float ay, float bx, float by, int color) {
            Path2D p = Path2D.create().tolerance(0.5f).moveTo(ax, ay);
            float bend = Math.max(12, Math.min(28, Math.abs(bx - ax) / 2));
            if (ay == by) p.lineTo(bx, by);
            else {
                // A branch leaves at once and runs level from there, so it passes under the row it left, not across its cards.
                p.cubicTo(ax + bend, ay, ax + bend - 14, by, ax + bend + 14, by);
                p.lineTo(bx, by);
            }
            return new Wire(List.of(ShapeNode.of(p).stroke(Stroke.of(color, 1.5f).cap(Stroke.Cap.ROUND)),
                    ShapeNode.of(Path2D.create().moveTo(bx - 5, by - 3).lineTo(bx, by).lineTo(bx - 5, by + 3)).stroke(Stroke.of(color, 1.5f))),
                    Math.min(ax, bx - 5) - 2, Math.min(ay, by - 3) - 2, Math.max(ax + bend + 14, bx) + 2, Math.max(ay, by + 3) + 2);
        }

        /** Those that shut each other out, joined at their lower edges by dashes. */
        private Wire between(CardWidget a, CardWidget b) {
            float ax = a.transform.x + CARD_W / 2, ay = a.transform.y + CARD_H, bx = b.transform.x + CARD_W / 2, by = b.transform.y + CARD_H;
            if (Math.abs(a.transform.y - b.transform.y) >= 1) { // one above the other: from edge to facing edge
                if (ay < by) by = b.transform.y; else ay = a.transform.y;
            } else { ay += 5; by += 5; }
            float length = (float) Math.hypot(bx - ax, by - ay);
            Path2D p = Path2D.create();
            for (float d = 0; d < length; d += 8) {
                float e = Math.min(length, d + 4);
                p.moveTo(ax + (bx - ax) * d / length, ay + (by - ay) * d / length).lineTo(ax + (bx - ax) * e / length, ay + (by - ay) * e / length);
            }
            return new Wire(List.of(ShapeNode.of(p).stroke(Stroke.of(look.barred(), 1.5f))),
                    Math.min(ax, bx) - 2, Math.min(ay, by) - 2, Math.max(ax, bx) + 2, Math.max(ay, by) + 2);
        }
    }
}
