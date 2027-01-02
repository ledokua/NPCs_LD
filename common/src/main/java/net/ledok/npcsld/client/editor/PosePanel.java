package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.npc.NpcData;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.npcsld.npc.NpcPose;
import net.ledok.vectorlib.client.canvas.Rect;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.Slider;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.ledok.vectorlib.client.canvas.widget.Toggle;
import net.ledok.vectorlib.client.canvas.widget.Widget;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Full-area pose editor modeled on Easy NPC's pose screens: Default (named poses), Basic (rotations),
 * Advanced (+ pivot offsets), Custom (+ scales). Each part block has a visibility checkbox, a ↺ reset and
 * X/Y/Z sliders; the ✎ swaps a row to exact-value text fields. Drags send live (throttled) and commit on
 * release. Editing sliders switches the pose to CUSTOM, seeded from the current pose so tweaks build on it.
 */
public final class PosePanel extends Widget {
    private enum Tab { DEFAULT, BASIC, ADVANCED, CUSTOM }
    private enum Row { ROT, POS, SCALE }

    private static final NpcPose.Part[] LEFT = { NpcPose.Part.HEAD, NpcPose.Part.RIGHT_ARM, NpcPose.Part.RIGHT_LEG };
    private static final NpcPose.Part[] RIGHT = { NpcPose.Part.BODY, NpcPose.Part.LEFT_ARM, NpcPose.Part.LEFT_LEG };

    /** Vanilla's riding pose in degrees: the baseline sliders show while the pose kind is SITTING. */
    private static final Map<NpcPose.Part, Vector3f> SITTING_BASE = Map.of(
            NpcPose.Part.RIGHT_ARM, new Vector3f(-36, 0, 0),
            NpcPose.Part.LEFT_ARM, new Vector3f(-36, 0, 0),
            NpcPose.Part.RIGHT_LEG, new Vector3f(-81, 18, 4.5f),
            NpcPose.Part.LEFT_LEG, new Vector3f(-81, -18, -4.5f));

    private record Preset(String name, NpcPose.Kind kind, Map<NpcPose.Part, Vector3f> rotations) {}

    private static final List<Preset> PRESETS = List.of(
            new Preset("Standing", NpcPose.Kind.STANDING, Map.of()),
            new Preset("Sitting", NpcPose.Kind.SITTING, Map.of()),
            new Preset("Zombie arms", NpcPose.Kind.CUSTOM, Map.of(
                    NpcPose.Part.RIGHT_ARM, new Vector3f(-90, 0, 0), NpcPose.Part.LEFT_ARM, new Vector3f(-90, 0, 0))),
            new Preset("T-pose", NpcPose.Kind.CUSTOM, Map.of(
                    NpcPose.Part.RIGHT_ARM, new Vector3f(0, 0, 90), NpcPose.Part.LEFT_ARM, new Vector3f(0, 0, -90))),
            new Preset("Wave", NpcPose.Kind.CUSTOM, Map.of(NpcPose.Part.RIGHT_ARM, new Vector3f(-150, 0, -10))),
            new Preset("Point", NpcPose.Kind.CUSTOM, Map.of(NpcPose.Part.RIGHT_ARM, new Vector3f(-90, 0, 0))),
            new Preset("Arms crossed-ish", NpcPose.Kind.CUSTOM, Map.of(
                    NpcPose.Part.RIGHT_ARM, new Vector3f(-50, -25, 0), NpcPose.Part.LEFT_ARM, new Vector3f(-50, 25, 0))),
            new Preset("Look down", NpcPose.Kind.CUSTOM, Map.of(NpcPose.Part.HEAD, new Vector3f(35, 0, 0))));

    private @Nullable NpcEntity npc;
    private @Nullable NpcEdit edit;
    private NpcData data = NpcData.DEFAULT;
    private Tab tab = Tab.BASIC;
    /** Rows ("PART:ROW") currently showing exact-value text fields instead of sliders. */
    private final Set<String> textRows = new HashSet<>();
    private @Nullable Runnable onBack;
    private long lastLiveSend;
    private final float[] previewLocal = new float[4];
    // Orbit view: drag rotates, scroll zooms (instead of the follow-mouse preview elsewhere).
    private float previewYaw = -20, previewPitch = 10, previewZoom = 1;
    private boolean rotatingPreview;

    public PosePanel() {
        super(240, 200);
    }

    public void show(NpcEntity npc) {
        this.npc = npc;
        this.edit = new NpcEdit(npc);
        this.data = npc.data();
        refresh();
    }

    public void onBack(Runnable r) { onBack = r; }

    /** Root-space {x1, y1, x2, y2} of the preview box, or null. */
    public float @Nullable [] previewRect() {
        if (npc == null || previewLocal[2] < 40) return null;
        float[] a = localToRoot(previewLocal[0], previewLocal[1]);
        float[] b = localToRoot(previewLocal[0] + previewLocal[2], previewLocal[1] + previewLocal[3]);
        return new float[] { a[0], a[1], b[0], b[1] };
    }

    @Override
    public Rect bounds() { return new Rect(0, 0, width, height); }

    @Override public void onHoverChanged(boolean hovered) { this.hovered = hovered; }
    @Override public void onFocusChanged(boolean focused) { this.focused = focused; }

    public float previewYaw() { return previewYaw; }
    public float previewPitch() { return previewPitch; }
    public float previewZoom() { return previewZoom; }

    private boolean inPreview(float x, float y) {
        return previewLocal[2] >= 40 && x >= previewLocal[0] && x <= previewLocal[0] + previewLocal[2]
                && y >= previewLocal[1] && y <= previewLocal[1] + previewLocal[3];
    }

    @Override
    public boolean onMouseDown(float x, float y, int button) {
        if (button == 0 && inPreview(x, y)) { rotatingPreview = true; return true; }
        return false;
    }

    @Override
    public void onMouseDrag(float x, float y, float dx, float dy, int button) {
        if (rotatingPreview) {
            previewYaw += dx * 1.5f;
            previewPitch = Math.max(-60, Math.min(80, previewPitch + dy));
        }
    }

    @Override
    public void onMouseUp(float x, float y, int button) { rotatingPreview = false; }

    @Override
    public boolean onScroll(float x, float y, double delta) {
        if (!inPreview(x, y)) return false;
        previewZoom = Math.max(0.4f, Math.min(2.5f, previewZoom * (float) Math.pow(1.1, delta)));
        return true;
    }

    @Override
    protected void rebuild() {
        add(Shapes.rect(0, 0, width, height).fill(0xFF232323));
        previewLocal[2] = 0;
        if (npc == null) return;

        // Top bar: back + tabs, pose seed dropdown on the right.
        Button back = Button.of(16, "◀", () -> { if (onBack != null) onBack.run(); });
        back.size(16, 14);
        add(back).at(8, 5);
        float tx = 28;
        for (Tab t : Tab.values()) {
            String label = t.name().charAt(0) + t.name().substring(1).toLowerCase(Locale.ROOT);
            float bw = 12 + label.length() * 6;
            Button b = Button.of(bw, label, () -> { tab = t; refresh(); });
            b.size(bw, 14);
            b.enabled(t != tab);
            add(b).at(tx, 5);
            tx += bw + 2;
        }
        float topY = 26;
        if (tab == Tab.DEFAULT) buildDefaultTab(topY);
        else buildSliderTab(topY);
    }

    /** The Default tab: named poses and the personal pose library on the left, the preview on the right. */
    private void buildDefaultTab(float topY) {
        float bw = 96, x = 10, y = topY;
        int col = 0;
        Button resetPose = Button.of(2 * bw + 4, "Reset pose", () -> apply(d -> d.withPose(
                d.pose().withKind(NpcPose.Kind.STANDING, Map.of()))));
        resetPose.size(2 * bw + 4, 16);
        add(resetPose).at(x, y);
        y += 20;
        for (Preset p : PRESETS) {
            Button b = Button.of(bw, p.name(), () -> apply(d -> d.withPose(d.pose().withKind(p.kind(),
                    p.kind() == NpcPose.Kind.CUSTOM ? p.rotations() : Map.of()))));
            b.size(bw, 16);
            add(b).at(x + col * (bw + 4), y);
            if (++col == 2) { col = 0; y += 20; }
        }
        if (col != 0) { col = 0; y += 20; }

        // Personal library: config/npcs_ld/poses/*.json on this client.
        y += 6;
        add(TextNode.of("my poses").at(x, y).color(0xFFB0B0B0).scale(0.8f).pickable(false));
        TextNode libraryStatus = TextNode.of("").at(x + 42, y).scale(0.8f).maxWidth((int) (2 * bw - 38)).ellipsis(true);
        libraryStatus.pickable(false);
        add(libraryStatus);
        y += 11;
        List<String> saved = PoseLibrary.list();
        for (String name : saved) {
            // Left click applies; right click offers delete.
            Button b = new Button(bw, 16, Component.literal(name),
                    () -> PoseLibrary.load(name).ifPresentOrElse(p -> apply(d -> d.withPose(p)),
                            () -> libraryStatus.text("§c" + name + " can't be read (see the log)"))) {
                @Override
                public boolean onMouseDown(float mx, float my, int button) {
                    if (button == 1) {
                        var c = canvas();
                        if (c != null) {
                            float[] root = localToRoot(mx, my);
                            net.ledok.vectorlib.client.canvas.widget.ContextMenu.create().width(90)
                                    .item("Delete", () -> { PoseLibrary.delete(name); PosePanel.this.refresh(); })
                                    .open(c, root[0], root[1]);
                        }
                        return true;
                    }
                    return super.onMouseDown(mx, my, button);
                }
            };
            add(b).at(x + col * (bw + 4), y);
            if (++col == 2) { col = 0; y += 20; }
        }
        if (col != 0) y += 20;
        Button save = Button.of(2 * bw + 4, "Save current pose…", this::savePosePopup);
        save.size(2 * bw + 4, 16);
        add(save).at(x, y);
        y += 22;

        setPreviewBox(10 + 2 * (bw + 4) + 6, topY, width - 10 - (10 + 2 * (bw + 4) + 6), height - topY - 12);
        add(TextNode.of("§8Pick a starting pose, then fine-tune it on the Basic / Advanced / Custom tabs. Saved poses live in config/npcs_ld/poses.")
                .at(10, y).scale(0.75f).maxWidth((int) (2 * (bw + 4))).pickable(false));
    }

    private void savePosePopup() {
        var c = canvas();
        if (c == null) return;
        float w = 240, h = 96;
        var popup = new net.ledok.vectorlib.client.canvas.CanvasGroup();
        popup.at((c.width() - w) / 2, (c.height() - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of("Save pose as").at(8, 8));
        TextNode wrong = popup.add(TextNode.of("").at(8, 43).color(0xFFFF8080).scale(0.75f).maxWidth((int) (w - 16)));
        String[] asked = { null };
        TextField field = new TextField(w - 16, "", null);
        field.size(w - 16, 16);
        popup.add(field).at(8, 22);
        Runnable confirm = () -> {
            String name = field.text().trim();
            if (name.isEmpty()) return;
            String file = PoseLibrary.fileName(name);
            if (PoseLibrary.list().contains(file) && !file.equals(asked[0])) {
                asked[0] = file;
                wrong.text("There is one called " + file + ". Save once more to replace it.");
                return;
            }
            try {
                PoseLibrary.save(name, data.pose());
            } catch (Exception e) {
                NpcsLd.LOGGER.error("Failed to save pose {}", name, e);
                wrong.text("not saved: " + GraphEditorScreen.reason(e));
                return;
            }
            c.closePopups();
            refresh();
        };
        field.onSubmit(confirm);
        popup.add(Button.of(70, "Save", confirm).size(70, 16)).at(w - 152, h - 22);
        popup.add(Button.of(70, "Cancel", c::closePopups).size(70, 16)).at(w - 78, h - 22);
        c.showPopup(null, popup);
        c.focus(field);
    }

    /** Basic / Advanced / Custom: part blocks in two columns around the preview. */
    private void buildSliderTab(float topY) {
        int rows = tab == Tab.BASIC ? 1 : tab == Tab.ADVANCED ? 2 : 3;
        float colW = Math.max(150, Math.min(230, (width - 130) / 2 - 16));
        float leftX = 10, rightX = width - colW - 10;
        float blockH = Math.max(13 + rows * 14 + 5, (height - topY - 16) / 3);
        for (int i = 0; i < 3; i++) {
            partBlock(leftX, topY + i * blockH, colW, LEFT[i], rows);
            partBlock(rightX, topY + i * blockH, colW, RIGHT[i], rows);
        }
        setPreviewBox(leftX + colW + 8, topY, rightX - 8 - (leftX + colW + 8), height - topY - 16);
        add(TextNode.of("§8rows: rotation° " + (rows > 1 ? "· offset " : "") + (rows > 2 ? "· scale " : "")
                        + "— sliders: drag · scroll · ←/→ · ✎ exact values — preview: drag rotates, scroll zooms")
                .at(width / 2, height - 11).align(TextNode.Align.CENTER).scale(0.75f)
                .maxWidth((int) (width - 20)).pickable(false));
    }

    private void setPreviewBox(float x, float y, float w, float h) {
        previewLocal[0] = x; previewLocal[1] = y; previewLocal[2] = w; previewLocal[3] = h;
        if (w >= 40) add(Shapes.roundRect(x, y, w, h, 4).fill(0xFF1B1D22).stroke(Stroke.of(0xFF3A4048, 1)));
    }

    private void partBlock(float x, float y, float w, NpcPose.Part part, int rows) {
        String name = part.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        boolean posed = data.pose().rotations().containsKey(part) || data.pose().positions().containsKey(part)
                || data.pose().scales().containsKey(part);
        boolean visible = !data.pose().hidden().contains(part);
        add(Toggle.of(12, "", visible, v -> apply(d -> d.withPose(d.pose().withHidden(part, !v))))).at(x, y);
        add(TextNode.of((posed ? "§f" : "§7") + name).at(x + 16, y + 2).scale(0.85f).pickable(false));
        Button reset = Button.of(14, "↺", () -> apply(d -> {
            NpcPose p = d.pose();
            var rot = without(p.rotations(), part);
            var pos = without(p.positions(), part);
            var sc = without(p.scales(), part);
            return d.withPose(new NpcPose(p.kind(), rot, pos, sc, p.hidden()));
        }));
        reset.size(14, 12);
        reset.enabled(posed);
        add(reset).at(x + w - 14, y);

        float ry = y + 13;
        sliderRow(x, ry, w, part, Row.ROT);
        if (rows > 1) sliderRow(x, ry + 14, w, part, Row.POS);
        if (rows > 2) sliderRow(x, ry + 28, w, part, Row.SCALE);
    }

    private void sliderRow(float x, float y, float w, NpcPose.Part part, Row row) {
        String key = part.name() + ":" + row.name();
        Vector3f v = displayed(part, row);
        float sw = (w - 16 - 4) / 3;
        float[] vals = { v.x, v.y, v.z };
        boolean editing = textRows.contains(key);
        if (editing) {
            TextField[] fs = new TextField[3];
            for (int i = 0; i < 3; i++) {
                TextField f = new TextField(sw, trim(vals[i], row), null);
                f.filter(t -> t.isEmpty() || t.matches("-?\\d*\\.?\\d*"));
                f.size(sw, 12);
                fs[i] = f;
                f.onSubmit(() -> commitTextRow(part, row, fs, key));
                add(f).at(x + i * (sw + 2), y);
            }
            Button done = Button.of(12, "✔", () -> commitTextRow(part, row, fs, key));
            done.size(12, 12);
            add(done).at(x + w - 12, y);
        } else {
            double min = row == Row.ROT ? -180 : row == Row.POS ? -16 : 0;
            double max = row == Row.ROT ? 180 : row == Row.POS ? 16 : 3;
            double step = row == Row.ROT ? 1 : row == Row.POS ? 0.5 : 0.05;
            for (int i = 0; i < 3; i++) {
                int axis = i;
                Slider s = new Slider(sw, min, max, step, vals[i], val -> setAxisLive(part, row, axis, val.floatValue()));
                s.formatter(val -> Component.literal(trim((float) (double) val, row) + (row == Row.ROT ? "°" : "")));
                s.onRelease(this::commit);
                s.size(sw, 12);
                add(s).at(x + i * (sw + 2), y);
            }
            Button edit = Button.of(12, "✎", () -> { textRows.add(key); refresh(); });
            edit.size(12, 12);
            add(edit).at(x + w - 12, y);
        }
    }

    private static String trim(float v, Row row) {
        if (row == Row.SCALE) return String.format(Locale.ROOT, "%.2f", v);
        return v == Math.round(v) ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
    }

    private void commitTextRow(NpcPose.Part part, Row row, TextField[] fs, String key) {
        try {
            Vector3f v = new Vector3f(parse(fs[0]), parse(fs[1]), parse(fs[2]));
            startFromNow();
            data = data.withPose(set(data.pose(), part, row, v));
        } catch (NumberFormatException ignored) {}
        textRows.remove(key);
        send();
        refresh();
    }

    private static float parse(TextField f) {
        String t = f.text().trim();
        return t.isEmpty() || t.equals("-") ? 0 : Float.parseFloat(t);
    }

    // ---------------------------------------------------------------- pose math

    /** What the row's sliders show: stored value, or the pose kind's baseline. */
    private Vector3f displayed(NpcPose.Part part, Row row) {
        NpcPose p = data.pose();
        return switch (row) {
            case ROT -> p.rotations().containsKey(part) ? p.rotations().get(part)
                    : p.kind() == NpcPose.Kind.SITTING ? SITTING_BASE.getOrDefault(part, new Vector3f()) : new Vector3f();
            case POS -> p.positions().getOrDefault(part, new Vector3f());
            case SCALE -> p.scales().getOrDefault(part, new Vector3f(1, 1, 1));
        };
    }

    /** Take the NPC as it is now, as CUSTOM, seeding rotations from its kind so edits build on what is visible. */
    private void startFromNow() {
        if (edit != null) data = edit.now();
        NpcPose p = data.pose();
        if (p.kind() == NpcPose.Kind.CUSTOM) return;
        Map<NpcPose.Part, Vector3f> rot = new LinkedHashMap<>();
        if (p.kind() == NpcPose.Kind.SITTING) SITTING_BASE.forEach((part, v) -> rot.put(part, new Vector3f(v)));
        data = data.withPose(new NpcPose(NpcPose.Kind.CUSTOM, rot, p.positions(), p.scales(), p.hidden()));
    }

    private static NpcPose set(NpcPose pose, NpcPose.Part part, Row row, Vector3f v) {
        return switch (row) {
            case ROT -> pose.withRotation(part, v);
            case POS -> pose.withPosition(part, v);
            case SCALE -> pose.withScale(part, v);
        };
    }

    private void setAxisLive(NpcPose.Part part, Row row, int axis, float value) {
        startFromNow();
        Vector3f v = new Vector3f(displayed(part, row));
        switch (axis) { case 0 -> v.x = value; case 1 -> v.y = value; case 2 -> v.z = value; }
        data = data.withPose(set(data.pose(), part, row, v));
        long now = System.currentTimeMillis();
        if (now - lastLiveSend >= 100) {
            lastLiveSend = now;
            send();
        }
    }

    private static Map<NpcPose.Part, Vector3f> without(Map<NpcPose.Part, Vector3f> map, NpcPose.Part part) {
        Map<NpcPose.Part, Vector3f> out = new LinkedHashMap<>(map);
        out.remove(part);
        return out;
    }

    private void commit() {
        send();
        refresh();
    }

    private void apply(UnaryOperator<NpcData> change) {
        if (edit != null) data = edit.now();
        data = change.apply(data);
        send();
        refresh();
    }

    private void send() {
        if (edit != null) edit.send(data);
    }
}
