package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.PortDef;
import net.ledok.vectorlib.client.canvas.Rect;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.widget.Widget;

/** A port dot on a node. Drag from any port to wire; candidates glow while a wire is being dragged. */
public final class PortWidget extends Widget {
    public static final float SIZE = 8;
    private final GraphView view;
    private final String nodeId;
    private final PortDef port;
    private boolean candidate;   // compatible with the wire being dragged
    private boolean target;      // the candidate under the pointer

    public PortWidget(GraphView view, String nodeId, PortDef port) {
        super(SIZE, SIZE);
        this.view = view;
        this.nodeId = nodeId;
        this.port = port;
    }

    public String nodeId() { return nodeId; }
    public PortDef port() { return port; }

    public void candidate(boolean c) { if (c != candidate) { candidate = c; refresh(); } }
    public void target(boolean t) { if (t != target) { target = t; refresh(); } }

    /** Styled as ⊕ — a creation port (Random node's spare output): wiring it makes a new slot. */
    private boolean plus;
    public void plus(boolean p) { if (p != plus) { plus = p; refresh(); } }

    /** Larger hit area than the drawn dot. */
    @Override
    public Rect bounds() { return new Rect(-3, -3, SIZE + 6, SIZE + 6); }

    @Override
    protected void rebuild() {
        int fill = port.kind() == PortDef.Kind.FLOW ? 0xFFE0E0E0 : 0xFFFFB703;
        int edge = target ? 0xFF80FF80 : candidate ? 0xFF40C040 : hovered ? 0xFFFFFF80 : 0xFF202020;
        float r = SIZE / 2;
        if (target || candidate || hovered) {
            add(Shapes.circle(r, r, r + 2.5f).fill((target ? 0x8080FF80 : candidate ? 0x5040C040 : 0x50FFFF80)));
        }
        if (plus) {
            add(Shapes.circle(r, r, r - 0.5f).fill(0xFF3A4A3A).stroke(Stroke.of(target || candidate || hovered ? edge : 0xFF70C070, 1)));
            add(Shapes.rect(r - 2.5f, r - 0.75f, 5, 1.5f).fill(0xFF9FE29F));
            add(Shapes.rect(r - 0.75f, r - 2.5f, 1.5f, 5).fill(0xFF9FE29F));
        } else if (port.kind() == PortDef.Kind.FLOW) {
            add(Shapes.circle(r, r, r - 0.5f).fill(fill).stroke(Stroke.of(edge, 1)));
        } else {
            add(Shapes.rect(0.5f, 0.5f, SIZE - 1, SIZE - 1).fill(fill).stroke(Stroke.of(edge, 1)));
        }
    }

    private float downX, downY;
    private boolean moved;

    @Override
    public boolean onMouseDown(float x, float y, int button) {
        float[] root = localToRoot(x, y);
        if (button == 1) {
            if (view.isWireSticky()) view.cancelWire(); else view.disconnectPort(this);
            return true;
        }
        if (button != 0) return false;
        if (view.isWireSticky()) { view.endWire(root[0], root[1]); return true; } // click to finish a sticky wire
        view.beginWire(this);
        downX = root[0]; downY = root[1];
        moved = false;
        return true;
    }

    @Override
    public void onMouseDrag(float x, float y, float dx, float dy, int button) {
        float[] root = localToRoot(x, y);
        if (Math.abs(root[0] - downX) > 3 || Math.abs(root[1] - downY) > 3) moved = true;
        view.updateWire(root[0], root[1]);
    }

    @Override
    public void onMouseUp(float x, float y, int button) {
        if (button != 0 || !view.isWireActive()) return;
        float[] root = localToRoot(x, y);
        if (!moved) { view.makeWireSticky(); return; } // a click: wire follows the pointer until the next click
        view.endWire(root[0], root[1]);
    }

    @Override
    public Cursor cursor() { return Cursor.CROSSHAIR; }
}
