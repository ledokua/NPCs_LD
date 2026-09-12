package net.ledok.npcsld.client.editor;

import net.ledok.vectorlib.client.canvas.Rect;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.widget.Widget;

/**
 * A rail's ⊕ button: click opens the add-pin menu; dropping a dragged wire on it creates a pin of the wire's
 * kind and connects it immediately. Glows like a port while a compatible wire is being dragged.
 */
public final class RailAddWidget extends Widget {
    public static final float W = 20, H = 18;

    private final GraphView view;
    private final boolean input;
    private boolean candidate, target;

    RailAddWidget(GraphView view, boolean input) {
        super(W, H);
        this.view = view;
        this.input = input;
        refresh();
    }

    boolean input() { return input; }
    void candidate(boolean c) { if (c != candidate) { candidate = c; refresh(); } }
    void target(boolean t) { if (t != target) { target = t; refresh(); } }

    @Override
    protected void rebuild() {
        int edge = target ? 0xFF80FF80 : candidate ? 0xFF40C040 : hovered ? 0xFFB0B0B0 : 0xFF15181D;
        if (target || candidate) add(Shapes.roundRect(-2.5f, -2.5f, W + 5, H + 5, 4).fill(target ? 0x6080FF80 : 0x3040C040));
        add(Shapes.roundRect(0, 0, W, H, 3).fill(0xF0303030).stroke(Stroke.of(edge, target || candidate ? 1.5f : 1)));
        add(TextNode.of("+").at(W / 2, 5).align(TextNode.Align.CENTER).color(0xFFE0E0E0).pickable(false));
    }

    @Override
    public Rect bounds() { return new Rect(-3, -3, W + 6, H + 6); }

    @Override
    public boolean hitTest(float x, float y) { return bounds().contains(x, y); }

    @Override
    public boolean onMouseDown(float x, float y, int button) {
        if (button != 0) return false;
        if (view.isWireSticky()) { view.dropWireOnAdd(this); return true; }
        view.pinAddMenu(input);
        return true;
    }

    @Override
    public Cursor cursor() { return Cursor.HAND; }
}
