package net.ledok.npcsld.compat.openpac;

import net.ledok.npcsld.util.Parse;
import net.ledok.npcsld.util.Codecs;
import net.ledok.npcsld.api.NpcsLdClientAddon;
import net.ledok.npcsld.client.editor.Forms;
import net.ledok.npcsld.client.editor.Forms.Field;
import net.ledok.npcsld.client.editor.Forms.Form;

import java.util.List;
import java.util.Locale;

import static net.ledok.npcsld.compat.openpac.OpenPacCompat.*;

/** Editor forms for {@link OpenPacCompat}. */
public final class OpenPacClient implements NpcsLdClientAddon {
    private static final List<String> WHOSE = List.of("any", "own", "party", "ally", "server", "wilderness");

    @Override
    public void registerClient() {
        Forms.group(MOD_ID, "Open Parties and Claims");

        Forms.condition(IN_CLAIM, "standing in a claim", () -> new InClaimCondition(Whose.ANY), Form.of(
                new Field<>("claimed by", Field.Kind.ENUM, WHOSE, c -> Codecs.key(c.whose()),
                        (c, v) -> new InClaimCondition(Whose.valueOf(v.toUpperCase(Locale.ROOT))))));

        Forms.condition(CLAIM_COUNT, "claimed chunks (count)", () -> new ClaimCountCondition(1, false), Form.of(
                new Field<>("amount (in a Wait For: NEW claims since it starts)", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.amount()),
                        (c, v) -> new ClaimCountCondition(Math.max(1, Parse.intOr(v, c.amount())), c.forceload())),
                new Field<>("count forceloaded chunks instead", Field.Kind.BOOL, List.of(),
                        c -> String.valueOf(c.forceload()),
                        (c, v) -> new ClaimCountCondition(c.amount(), Boolean.parseBoolean(v)))));

        Forms.condition(CHUNKS_CLAIMED, "chunks claimed (wait for only)", () -> new ChunksClaimedCondition(1), Form.of(
                new Field<>("claims (counted from when the wait starts)", Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.amount()),
                        (c, v) -> new ChunksClaimedCondition(Math.max(1, Parse.intOr(v, c.amount()))))));

        Forms.action(BONUS_CLAIMS, "grant bonus claims", () -> new BonusClaimsAction(0, 0), Form.of(
                new Field<>("extra chunk claims (+/-)", Field.Kind.INT, List.of(),
                        a -> String.valueOf(a.claims()),
                        (a, v) -> new BonusClaimsAction(Parse.intOr(v, a.claims()), a.forceloads())),
                new Field<>("extra forceloads (+/-)", Field.Kind.INT, List.of(),
                        a -> String.valueOf(a.forceloads()),
                        (a, v) -> new BonusClaimsAction(a.claims(), Parse.intOr(v, a.forceloads())))));

        Forms.action(UNCLAIM_ALL, "unclaim ALL player chunks", () -> new UnclaimAllAction(""), Form.of(
                new Field<>("dimension (empty = every dimension)", Field.Kind.RESOURCE, List.of("@dimensions"),
                        UnclaimAllAction::dimension,
                        (a, v) -> new UnclaimAllAction(v.trim()))));
    }
}
