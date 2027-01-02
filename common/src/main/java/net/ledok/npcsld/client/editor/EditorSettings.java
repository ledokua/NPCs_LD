package net.ledok.npcsld.client.editor;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.ledok.npcsld.NpcsLd;
import net.ledok.vectorlib.platform.Services;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Client-side editor preferences, persisted to {@code config/npcs_ld/editor.json}. */
public final class EditorSettings {
    public enum WireStyle { CURVES, DIRECT, SQUARE }

    public WireStyle wireStyle = WireStyle.CURVES;
    /** Color wires by branch: a fan-out's first wire keeps its color, every further wire starts a new one. */
    public boolean colorWires = true;
    public boolean snapNodes = false;
    public int nodeGridX = 17;
    public int nodeGridY = 17;
    public boolean snapWaypoints = false;
    public int waypointGridX = 17;
    public int waypointGridY = 17;


    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static EditorSettings instance;

    public static EditorSettings get() {
        if (instance == null) {
            instance = new EditorSettings();
            try {
                Path file = file();
                if (Files.isRegularFile(file)) {
                    EditorSettings loaded = GSON.fromJson(Files.readString(file), EditorSettings.class);
                    if (loaded != null) instance = loaded;
                }
            } catch (Exception e) {
                NpcsLd.LOGGER.warn("Could not read editor settings: {}", e.toString());
            }
            instance.sanitize();
        }
        return instance;
    }

    public void save() {
        sanitize();
        try {
            Path file = file();
            Files.createDirectories(file.getParent());
            net.ledok.npcsld.util.LocalFiles.write(file, GSON.toJson(this));
        } catch (IOException e) {
            NpcsLd.LOGGER.warn("Could not save editor settings: {}", e.toString());
        }
    }

    private void sanitize() {
        if (wireStyle == null) wireStyle = WireStyle.CURVES;
        nodeGridX = clampGrid(nodeGridX);
        nodeGridY = clampGrid(nodeGridY);
        waypointGridX = clampGrid(waypointGridX);
        waypointGridY = clampGrid(waypointGridY);
    }

    private static int clampGrid(int v) { return Math.max(2, Math.min(200, v)); }

    /** Round to a grid spacing (used by the explicit "apply to existing" actions, ignoring the toggles). */
    public static float snap(float v, int grid) { return Math.round(v / grid) * (float) grid; }

    /** Snap a node x coordinate if node snapping is on (always rounds to whole units). */
    public float snapNodeX(float v) { return snapNodes ? snap(v, nodeGridX) : Math.round(v); }
    public float snapNodeY(float v) { return snapNodes ? snap(v, nodeGridY) : Math.round(v); }

    /** Snap a waypoint coordinate if waypoint snapping is on (always rounds to whole units). */
    public float snapWaypointX(float v) { return snapWaypoints ? snap(v, waypointGridX) : Math.round(v); }
    public float snapWaypointY(float v) { return snapWaypoints ? snap(v, waypointGridY) : Math.round(v); }

    private static Path file() {
        return Services.PLATFORM.getConfigDirectory().resolve(NpcsLd.MOD_ID).resolve("editor.json");
    }
}
