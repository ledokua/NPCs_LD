package net.ledok.npcsld.client.quest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where each quest stands on the map: a chain runs along one row from left to right, a branch starts a row of its own
 * below. Every quest is to the right of all those it comes after. Quests on their own are gathered underneath.
 */
public final class QuestMapLayout {
    public record Cell(int column, int row) {}

    private final Map<String, List<String>> before = new LinkedHashMap<>();
    /** Each quest's next ones, given only to the furthest of those it comes after, so that all together make trees. */
    private final Map<String, List<String>> next = new HashMap<>();
    private final Map<String, Integer> column = new HashMap<>(), length = new HashMap<>();
    private final Map<String, Cell> cells = new LinkedHashMap<>();
    private int rows;

    private QuestMapLayout() {}

    /**
     * @param after quest → those it comes after, in the order they are to be shown; unknown ones are ignored
     * @param wide  how many quests without any link stand side by side
     */
    public static Map<String, Cell> of(Map<String, List<String>> after, int wide) {
        QuestMapLayout l = new QuestMapLayout();
        after.forEach((id, all) -> l.before.put(id, all.stream().filter(a -> after.containsKey(a) && !a.equals(id)).distinct().toList()));
        for (String id : l.before.keySet()) l.column(id, new HashSet<>());
        Set<String> linked = new HashSet<>();
        l.before.forEach((id, all) -> {
            if (all.isEmpty()) return;
            linked.add(id);
            linked.addAll(all);
            all.stream().filter(a -> l.column.get(a) < l.column.get(id)).max(Comparator.comparing(l.column::get))
                    .ifPresent(a -> l.next.computeIfAbsent(a, k -> new ArrayList<>()).add(id));
        });
        Set<String> led = new HashSet<>();
        l.next.values().forEach(led::addAll);
        for (String id : l.before.keySet()) if (linked.contains(id) && !led.contains(id)) l.place(id, l.rows++);
        int alone = 0;
        for (String id : l.before.keySet()) {
            if (!linked.contains(id)) l.cells.put(id, new Cell(alone % Math.max(1, wide), l.rows + alone++ / Math.max(1, wide)));
        }
        return l.cells;
    }

    /** One past the furthest of those before it. A quest that in the end waits for itself is taken as a beginning. */
    private int column(String id, Set<String> way) {
        Integer known = column.get(id);
        if (known != null) return known;
        if (!way.add(id)) return -1;
        int at = 0;
        for (String a : before.get(id)) at = Math.max(at, column(a, way) + 1);
        way.remove(id);
        column.put(id, at);
        return at;
    }

    private int length(String id) {
        Integer known = length.get(id);
        if (known != null) return known;
        int most = 0;
        for (String n : next.getOrDefault(id, List.of())) most = Math.max(most, length(n));
        length.put(id, most + 1);
        return most + 1;
    }

    /** The longest way on keeps the row; the rest go below, and below what branches off further along. */
    private void place(String id, int row) {
        cells.put(id, new Cell(column.get(id), row));
        List<String> on = new ArrayList<>(next.getOrDefault(id, List.of()));
        on.sort(Comparator.comparing((String n) -> -length(n)));
        for (int i = 0; i < on.size(); i++) place(on.get(i), i == 0 ? row : rows++);
    }
}
