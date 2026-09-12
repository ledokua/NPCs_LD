package net.ledok.npcsld.compat.busylib;

import net.ledok.busylib.BusyReasons;
import net.ledok.npcsld.api.NpcsLdClientAddon;
import net.ledok.npcsld.client.editor.Forms;
import net.ledok.npcsld.client.editor.Forms.Field;
import net.ledok.npcsld.client.editor.Forms.Form;
import net.ledok.npcsld.client.editor.SuggestionPicker;

import java.util.List;
import java.util.Optional;

import static net.ledok.npcsld.compat.busylib.BusyLibCompat.BUSY;
import static net.ledok.npcsld.compat.busylib.BusyLibCompat.MOD_ID;

/** Editor form and reason picker for {@link BusyLibCompat}. */
public final class BusyLibClient implements NpcsLdClientAddon {
    @Override
    public void registerClient() {
        Forms.group(MOD_ID, "BusyLib");

        // The well-known reasons the LeDok mods set. Arenas_LD's wave arenas use "arenas_ld:arena", which
        // has no BusyReasons constant. Any other string can still be typed.
        SuggestionPicker.register("@busy_reasons", () -> List.of(
                BusyReasons.IN_DUEL, BusyReasons.IN_QUEUE,
                "arenas_ld:arena", BusyReasons.IN_DUNGEON, BusyReasons.IN_RAID, BusyReasons.IN_MOB_ARENA,
                BusyReasons.IN_MENU));

        Forms.condition(BUSY, "player busy", () -> new BusyLibCompat.BusyCondition(true, Optional.empty()), Form.of(
                new Field<>("must be", Field.Kind.ENUM, List.of("busy", "free"),
                        c -> c.busy() ? "busy" : "free",
                        (c, v) -> new BusyLibCompat.BusyCondition(v.equals("busy"), c.reason())),
                new Field<>("reason (empty = any)", Field.Kind.RESOURCE, List.of("@busy_reasons"),
                        c -> c.reason().orElse(""),
                        (c, v) -> new BusyLibCompat.BusyCondition(c.busy(), v.isBlank() ? Optional.empty() : Optional.of(v.trim())))));
    }
}
