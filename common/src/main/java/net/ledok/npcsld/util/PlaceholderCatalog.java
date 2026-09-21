package net.ledok.npcsld.util;

import java.util.List;
import java.util.Set;

/**
 * The placeholders an author can write, as the text editor's {PH} menu offers them. Resolution lives
 * elsewhere — {@link Placeholders} on the server, the client's display pass for {@code {key:}} and
 * {@code {item:}}, {@link ItemPlaceholders} for chat — so a new placeholder needs an entry here as well.
 */
public final class PlaceholderCatalog {
    private PlaceholderCatalog() {}

    /** How the editor inserts it: as written, or through a picker. */
    public enum Kind { TEXT, LANG, KEY, ITEM, IMAGE }

    /** What the edited text is: shown by the dialog client (lines, options, bubbles), or sent to vanilla chat/title. */
    public enum Scope {
        /** Dialog text the client wraps (a line's body, a bubble): sized items and images get lines of their own. */
        DIALOG,
        /** One-line dialog text (options): items and images stay inline whatever size is written. */
        OPTION,
        /** Text sent to vanilla chat, action bar or title. */
        MESSAGE
    }

    /** {@code token} is what gets inserted; a picker kind's token ends in {@code :}} and is completed by the picker. */
    public record Entry(String token, String label, Kind kind, Set<Scope> scopes) {}

    private static final Set<Scope> ALL = Set.of(Scope.DIALOG, Scope.OPTION, Scope.MESSAGE);
    /** Shown by the dialog client, which resolves what vanilla chat cannot. */
    private static final Set<Scope> CLIENT = Set.of(Scope.DIALOG, Scope.OPTION);

    public static final List<Entry> ENTRIES = List.of(
            new Entry("{player}", "player name", Kind.TEXT, ALL),
            new Entry("{player_uuid}", "player UUID", Kind.TEXT, ALL),
            new Entry("{npc}", "NPC name", Kind.TEXT, ALL),
            new Entry("{npc_uuid}", "NPC UUID", Kind.TEXT, ALL),
            new Entry("{x} {y} {z}", "player block position", Kind.TEXT, ALL),
            new Entry("{t:}", "translation key…", Kind.LANG, ALL),
            new Entry("{key:}", "key binding…", Kind.KEY, CLIENT),
            new Entry("{item:}", "item…", Kind.ITEM, ALL),
            new Entry("{image:}", "image…", Kind.IMAGE, CLIENT),
            new Entry("{player_head}", "viewer's own face", Kind.TEXT, CLIENT),
            new Entry("{npc_head}", "NPC's face", Kind.TEXT, CLIENT));

    public static List<Entry> forScope(Scope scope) {
        return ENTRIES.stream().filter(e -> e.scopes().contains(scope)).toList();
    }
}
