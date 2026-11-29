package net.ledok.npcsld.compat.combatroll;

import net.ledok.npcsld.api.NpcsLdClientAddon;
import net.ledok.npcsld.client.editor.Forms;
import net.ledok.npcsld.client.editor.Forms.Field;
import net.ledok.npcsld.client.editor.Forms.Form;
import net.ledok.npcsld.util.Parse;

import java.util.List;

import static net.ledok.npcsld.compat.combatroll.CombatRollCompat.*;

/** Editor form for {@link CombatRollCompat}. */
public final class CombatRollClient implements NpcsLdClientAddon {
    public void registerClient() {
        Forms.condition(ROLL, "rolls made (wait for only)", () -> new RollCondition(1), Form.of(
                new Field<>("times (counted from when the wait starts)", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.amount()),
                        (c, v) -> new RollCondition(Math.max(1, Parse.intOr(v, c.amount()))))));
    }
}
