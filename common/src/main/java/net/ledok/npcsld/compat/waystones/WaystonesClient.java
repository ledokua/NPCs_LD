package net.ledok.npcsld.compat.waystones;

import net.ledok.npcsld.api.NpcsLdClientAddon;
import net.ledok.npcsld.client.editor.Forms;
import net.ledok.npcsld.client.editor.Forms.Field;
import net.ledok.npcsld.client.editor.Forms.Form;
import net.ledok.npcsld.util.Parse;

import java.util.List;

import static net.ledok.npcsld.compat.waystones.WaystonesCompat.*;

/**
 * Editor forms for {@link WaystonesCompat}. Names are typed, not picked: the client only knows the
 * waystones this player has activated, which is exactly the wrong list while building a dialog.
 */
public final class WaystonesClient implements NpcsLdClientAddon {
    @Override
    public void registerClient() {
        Forms.group(MOD_ID, "Waystones");

        Forms.condition(ACTIVATED, "waystone activated", () -> new ActivatedCondition(""), Form.of(
                new Field<>("waystone name, or its x y z (empty = any waystone)", Field.Kind.TEXT, List.of(),
                        ActivatedCondition::name, (c, v) -> new ActivatedCondition(v))));

        Forms.condition(ACTIVATED_COUNT, "waystones activated (count)", () -> new ActivatedCountCondition(1), Form.of(
                new Field<>("amount (in a Wait For: NEW ones since it starts)", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.amount()),
                        (c, v) -> new ActivatedCountCondition(Math.max(1, Parse.intOr(v, c.amount()))))));

        Forms.condition(TELEPORTED, "teleported via waystone (wait for only)", () -> new TeleportedCondition("", 1), Form.of(
                new Field<>("waystone name, or its x y z (empty = any waystone)", Field.Kind.TEXT, List.of(),
                        TeleportedCondition::name, (c, v) -> new TeleportedCondition(v, c.amount())),
                new Field<>("amount (teleports since the Wait For starts)", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.amount()),
                        (c, v) -> new TeleportedCondition(c.name(), Math.max(1, Parse.intOr(v, c.amount()))))));

        Forms.action(ACTIVATE, "activate / forget waystone", () -> new ActivateAction("", true), Form.of(
                new Field<>("waystone name, or its x y z", Field.Kind.TEXT, List.of(),
                        ActivateAction::name, (a, v) -> new ActivateAction(v, a.activate())),
                new Field<>("do", Field.Kind.ENUM, List.of("activate", "forget"),
                        a -> a.activate() ? "activate" : "forget",
                        (a, v) -> new ActivateAction(a.name(), v.equals("activate")))));

        Forms.action(WARP, "teleport to waystone", () -> new WarpAction("", true), Form.of(
                new Field<>("waystone name, or its x y z", Field.Kind.TEXT, List.of(),
                        WarpAction::name, (a, v) -> new WarpAction(v, a.free())),
                new Field<>("free (skip xp / scroll costs)", Field.Kind.BOOL, List.of(),
                        a -> String.valueOf(a.free()), (a, v) -> new WarpAction(a.name(), Boolean.parseBoolean(v)))));
    }
}
