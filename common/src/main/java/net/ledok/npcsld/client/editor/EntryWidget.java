package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.PortDef;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.widget.Widget;

import java.util.List;

/**
 * The graph's entry point as a pseudo-node with one multi output: wire it to every node that may start the
 * conversation (through condition / gate nodes for conditional starts).
 */
public final class EntryWidget extends Widget {
    public static final String ID = "$entry";
    public static final String PORT = "start";
    public static final float WIDTH = 90, HEIGHT = 34, HEADER = 14, PAD = 6;
    private final GraphView view;
    private final int count;
    private PortWidget port;
    private boolean dragging;

    public EntryWidget(GraphView view, int entryCount, float x, float y) {
        super(WIDTH, HEIGHT);
        this.view = view;
        this.count = entryCount;
        transform.translate(x, y);
        refresh();
    }

    public List<PortWidget> ports() { return port == null ? List.of() : List.of(port); }

    public static PortDef port() { return PortDef.flowOutMulti(PORT); }

    public float[] portCenter() { return new float[] { width, HEADER + (HEIGHT - HEADER) / 2 }; }

    @Override
    protected void rebuild() {
        int border = hovered ? 0xFFB0B0B0 : 0xFF202020;
        add(Shapes.roundRect(0, 0, width, height, 3).fill(0xF0303030).stroke(Stroke.of(border, 1)));
        add(Shapes.roundRect(0, 0, width, HEADER, 3).fill(NodeFactory.ENTRY_COLOR));
        add(Shapes.rect(0, HEADER - 3, width, 3).fill(NodeFactory.ENTRY_COLOR));
        add(TextNode.of("Entry").at(PAD, 3).color(0xFF101010).scale(0.9f));
        float[] c = portCenter();
        String label = count == 0 ? "§c(not wired)" : "§7start";
        add(TextNode.of(label).at(PAD, c[1] - 3).color(0xFFE0E0E0).scale(0.7f));
        port = new PortWidget(view, ID, port());
        port.at(c[0] - PortWidget.SIZE / 2, c[1] - PortWidget.SIZE / 2);
        add(port);
    }

    @Override
    public boolean hitTest(float x, float y) { return x >= 0 && y >= 0 && x <= width + 4 && y < height; }

    private long lastClick;

    @Override
    public boolean onMouseDown(float x, float y, int button) {
        if (button != 0) return false;
        dragging = true;
        long now = System.currentTimeMillis();
        if (now - lastClick < 350) { lastClick = 0; view.entryClicked(); } // double-click opens the entries panel
        else lastClick = now;
        return true;
    }

    @Override
    public void onMouseDrag(float x, float y, float dx, float dy, int button) {
        if (dragging) transform.translate(transform.x + dx, transform.y + dy);
    }

    @Override
    public void onMouseUp(float x, float y, int button) { dragging = false; }

    @Override
    public Cursor cursor() { return Cursor.MOVE; }
}
