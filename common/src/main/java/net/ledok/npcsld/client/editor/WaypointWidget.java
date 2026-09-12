package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.Edge;
import net.ledok.vectorlib.client.canvas.Rect;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.widget.Widget;

/**
 * A draggable reroute point on a wire. Drag to move (the whole selection moves with it when it is part of one),
 * Shift+click to add to the selection, RMB or double-click to remove.
 */
public final class WaypointWidget extends Widget {
    private static final float R = 3.5f;
    private final GraphView view;
    private final Edge edge;
    private final int index;
    private boolean dragging, selected, clickOnSelected;
    private float startX, startY;
    private long lastClick;

    public WaypointWidget(GraphView view, Edge edge, int index) {
        super(R * 2, R * 2);
        this.view = view;
        this.edge = edge;
        this.index = index;
        var p = edge.points().get(index);
        transform.translate(p.x() - R, p.y() - R);
        refresh();
    }

    public Edge edge() { return edge; }
    public int index() { return index; }
    /** World-space centre. */
    public float[] center() { return new float[] { transform.x + R, transform.y + R }; }
    /** Move so the centre lands on {@code (cx, cy)} (world space). */
    public void centerAt(float cx, float cy) { transform.translate(cx - R, cy - R); }
    public void selected(boolean s) { if (s != selected) { selected = s; refresh(); } }

    @Override
    public Rect bounds() { return new Rect(-2, -2, R * 2 + 4, R * 2 + 4); }

    @Override
    protected void rebuild() {
        int edgeColor = selected ? 0xFF3A86FF : hovered ? 0xFFFFFFFF : 0xFF202020;
        add(Shapes.circle(R, R, hovered || dragging || selected ? R + 1 : R).fill(selected ? 0xFFD0E4FF : 0xFFB0B0B0).stroke(Stroke.of(edgeColor, 1)));
    }

    @Override
    public boolean onMouseDown(float x, float y, int button) {
        if (button == 1) { view.removeWaypoint(edge, index); return true; }
        if (button != 0) return false;
        long now = System.currentTimeMillis();
        if (now - lastClick < 350) { view.removeWaypoint(edge, index); return true; }
        lastClick = now;
        boolean shift = net.minecraft.client.gui.screens.Screen.hasShiftDown();
        clickOnSelected = !shift && selected;
        if (!clickOnSelected) view.selectWaypoint(this, shift);
        dragging = true;
        startX = transform.x; startY = transform.y;
        view.beginMove();
        return true;
    }

    @Override
    public void onMouseDrag(float x, float y, float dx, float dy, int button) {
        if (dragging) view.moveSelected(dx, dy);
    }

    @Override
    public void onMouseUp(float x, float y, int button) {
        if (!dragging) return;
        dragging = false;
        boolean moved = transform.x != startX || transform.y != startY;
        if (moved) view.commitMove();
        else if (clickOnSelected) view.selectWaypoint(this, false);
        clickOnSelected = false;
    }

    @Override
    public Cursor cursor() { return Cursor.MOVE; }
}
