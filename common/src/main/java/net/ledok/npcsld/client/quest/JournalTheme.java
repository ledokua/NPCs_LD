package net.ledok.npcsld.client.quest;

import net.ledok.npcsld.NpcsLd;
import net.ledok.vectorlib.client.canvas.NineSlicePanel;
import net.ledok.vectorlib.client.canvas.Theme;
import net.ledok.vectorlib.client.canvas.widget.WidgetStyle;
import net.ledok.vectorlib.client.canvas.widget.WidgetStyle.Skin;

/** The parchment dialogs' look for the journal: the same textures, so a resource pack that redraws them redraws both. */
final class JournalTheme {
    static final int INK = 0xFF2B1B0E, INK_MID = 0xFF5F452B, INK_DIM = 0xFF86704F;
    static final int GOLD = 0xFF9A5B00, GREEN = 0xFF2F6B1A, HAIR = 0x40533817;
    static final int ROW = 0x1E6B4316, ROW_ON = 0x406B4316;

    private static final String PATH = "textures/gui/themes/parchment/";

    private static Skin button(String state) {
        return new Skin.NineSlice(NpcsLd.id(PATH + "button_" + state + ".png"), 32, 16, 4);
    }

    private static final WidgetStyle WIDGETS = new WidgetStyle(
            button("normal"), button("hover"), button("hover"), button("disabled"),
            new Skin.Flat(0x30FFF6DC, 0xFF8A6A3E, 1, 1), new Skin.Flat(0x50FFF6DC, 0xFF5F452B, 1, 1),
            new Skin.Flat(0xFFEAD9B0, 0xFF5F452B, 1, 2),
            0xFF3B2612, 0xFF000000, 0xFF7A7060, INK_DIM, GOLD, 0x60C08A30,
            16, 16, 4, false);

    static final Theme THEME = new Theme(0xFFEAD9B0, 0x186B4316, HAIR, INK, INK_MID, INK_DIM, GOLD, GREEN, 0xFFA05A00, 0xFF9A2A1A,
            0, 0x106B4316, 0x00000000, WIDGETS);

    private JournalTheme() {}

    static NineSlicePanel panel(float w, float h) {
        return NineSlicePanel.of(NpcsLd.id(PATH + "panel.png"), 48, 48).insets(8).centerMode(NineSlicePanel.Mode.TILE).bounds(0, 0, w, h);
    }
}
