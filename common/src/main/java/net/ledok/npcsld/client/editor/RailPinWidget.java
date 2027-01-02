package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.PortDef;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.InputPinNode;
import net.ledok.vectorlib.client.canvas.Rect;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.widget.Widget;
import net.minecraft.client.gui.screens.Screen;

/**
 * One group pin docked on the editor's side rails (inputs left, outputs right, Satisfactory-modeler style).
 * The dot on the inner edge wires like any port; click selects the pin (rename / kind in the inspector),
 * right-click opens reorder / delete.
 */
public final class RailPinWidget extends Widget {
    public static final float W = 46, H = 18;

    private final GraphView view;
    private final GraphNode pin;
    private final boolean left;
    private PortWidget port;
    private boolean selected;

    public RailPinWidget(GraphView view, GraphNode pin, boolean left) {
        super(W, H);
        this.view = view;
        this.pin = pin;
        this.left = left;
        refresh();
    }

    public GraphNode pin() { return pin; }
    public PortWidget portWidget() { return port; }
    public void selected(boolean s) { if (s != selected) { selected = s; refresh(); } }

    private PortDef.Kind kind() {
        return pin instanceof InputPinNode ip ? ip.kind() : ((net.ledok.npcsld.dialog.node.OutputPinNode) pin).kind();
    }

    @Override
    protected void rebuild() {
        boolean bool = kind() == PortDef.Kind.BOOL;
        int border = selected ? 0xFFFFFFFF : hovered ? 0xFFB0B0B0 : 0xFF15181D;
        add(Shapes.roundRect(0, 0, W, H, 3).fill(0xF0303030).stroke(Stroke.of(border, selected ? 1.5f : 1)));
        int accent = bool ? 0xFFFFB703 : left ? 0xFFFFD166 : 0xFFF4845F;
        add(Shapes.rect(left ? 0 : W - 2.5f, 0, 2.5f, H).fill(accent));
        add(TextNode.of(pin.id()).at(left ? 6 : W - 6, 5.5f).align(left ? TextNode.Align.LEFT : TextNode.Align.RIGHT)
                .color(0xFFE0E0E0).scale(0.7f).maxWidth((int) (W - 12)).ellipsis(true).pickable(false));
        port = new PortWidget(view, pin.id(), pin.ports().get(0));
        float px = left ? W : 0; // the dot sits on the inner edge, toward the canvas
        port.at(px - PortWidget.SIZE / 2, H / 2 - PortWidget.SIZE / 2);
        add(port);
    }

    /** The port dot sticks out toward the canvas; include it for picking. */
    @Override
    public Rect bounds() { return new Rect(-5, -2, W + 10, H + 4); }

    @Override
    public boolean hitTest(float x, float y) { return bounds().contains(x, y); }

    private long lastClick;

    @Override
    public boolean onMouseDown(float x, float y, int button) {
        if (view.isWireSticky()) { view.cancelWire(); return true; }
        if (button == 0) {
            long now = System.currentTimeMillis();
            if (now - lastClick < 350) { lastClick = 0; view.openNode(pin.id()); return true; }
            lastClick = now;
            view.selectPin(pin.id(), Screen.hasShiftDown());
            return true;
        }
        if (button == 1) {
            float[] root = localToRoot(x, y);
            view.openPinMenu(this, root[0], root[1]);
            return true;
        }
        return false;
    }

    @Override
    public Cursor cursor() { return Cursor.HAND; }
}
