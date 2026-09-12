package net.ledok.npcsld.fabric.compat.economy;

import net.ledok.npcsld.api.NpcsLdClientAddon;
import net.ledok.npcsld.client.editor.Forms;
import net.ledok.npcsld.client.editor.Forms.Field;
import net.ledok.npcsld.client.editor.Forms.Form;
import net.ledok.npcsld.dialog.condition.ItemCondition;
import net.ledok.npcsld.util.Codecs;
import net.ledok.npcsld.util.Parse;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static net.ledok.npcsld.fabric.compat.economy.EconomyLdCompat.*;

/** Editor forms for {@link EconomyLdCompat}. Amounts are raw currency units, as {@code /balance} shows them. */
public final class EconomyLdClient implements NpcsLdClientAddon {
    @Override
    public void registerClient() {
        Forms.group(MOD_ID, "Economy");

        Forms.condition(BALANCE_COND, "balance", () -> new BalanceCondition(100, Long.MAX_VALUE), Form.of(
                new Field<>("at least", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.min()),
                        (c, v) -> new BalanceCondition(Math.max(0, Parse.longOr(v, c.min())), c.max())),
                new Field<>("at most (blank = no limit)", Field.Kind.INT, List.of(),
                        c -> c.max() == Long.MAX_VALUE ? "" : String.valueOf(c.max()),
                        (c, v) -> new BalanceCondition(c.min(), v.isBlank() ? Long.MAX_VALUE : Math.max(0, Parse.longOr(v, c.max()))))));

        Forms.condition(BOUGHT_COND, "bought from a shop (wait for only)",
                () -> new BoughtCondition(Optional.empty(), 1), Form.of(
                new Field<>("item (or #tag, empty = anything)", Field.Kind.ITEM, List.of(),
                        BoughtCondition::itemString,
                        (c, v) -> v.isBlank() ? new BoughtCondition(Optional.empty(), c.amount())
                                : ItemCondition.parseItem(v.trim())
                                        .map(e -> new BoughtCondition(Optional.of(e), c.amount())).orElse(c)),
                new Field<>("items bought (from when the wait starts)", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.amount()),
                        (c, v) -> new BoughtCondition(c.item(), Math.max(1, Parse.intOr(v, c.amount()))))));

        Forms.action(BALANCE_ACTION, "give / take / set balance", () -> new BalanceAction(Op.GIVE, 100), Form.of(
                new Field<>("do", Field.Kind.ENUM, List.of("give", "take", "set"),
                        a -> Codecs.key(a.op()),
                        (a, v) -> new BalanceAction(Op.valueOf(v.toUpperCase(Locale.ROOT)), a.amount())),
                new Field<>("amount (a failed take does nothing — gate with a balance condition)", Field.Kind.INT, List.of(),
                        a -> String.valueOf(a.amount()),
                        (a, v) -> new BalanceAction(a.op(), Math.max(0, Parse.longOr(v, a.amount()))))));
    }
}
