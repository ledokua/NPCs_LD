package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.NpcsLd;
import net.ledok.vectorlib.client.canvas.ImageNode;
import net.minecraft.resources.ResourceLocation;

/** The editor's icon textures ({@code assets/npcs_ld/textures/gui/icons/<name>.png}). */
public final class EditorIcons {
    public static final String IMPORT = "import";
    public static final String EXPORT = "export";
    public static final String COPY = "copy";
    public static final String PASTE = "paste";
    public static final String TRASH = "trashbin";
    public static final String INFO = "info";
    public static final String OPTIONS = "options";
    public static final String WARNING = "warning";

    private EditorIcons() {}

    /** The icon drawn into a {@code size × size} box at {@code (x, y)}. The warning icon is a 32² texture. */
    public static ImageNode of(String name, float x, float y, float size) {
        int tex = WARNING.equals(name) ? 32 : 16;
        return ImageNode.of(texture(name), x, y, size, size, tex, tex);
    }

    public static ResourceLocation texture(String name) {
        return NpcsLd.id("textures/gui/icons/" + name + ".png");
    }
}
