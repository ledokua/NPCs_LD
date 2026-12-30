package net.ledok.npcsld.client.quest;

import net.ledok.npcsld.client.quest.QuestMapLayout.Cell;
import net.ledok.npcsld.client.quest.QuestBranches.Quest;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class QuestMapLayoutTest {
    private static Map<String, List<String>> quests(String... lines) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (String l : lines) {
            String[] p = l.split(" < ");
            out.put(p[0], p.length == 1 ? List.of() : List.of(p[1].split(" ")));
        }
        return out;
    }

    @Test
    void aChainKeepsItsRowAndABranchGetsOneOfItsOwn() {
        var at = QuestMapLayout.of(quests("a", "side < a", "b < a", "c < b", "d < c", "off < c"), 4);
        assertEquals(new Cell(0, 0), at.get("a"));
        assertEquals(new Cell(1, 0), at.get("b"));
        assertEquals(new Cell(3, 0), at.get("d"));
        assertEquals(new Cell(3, 1), at.get("off"), "what branches off later lies nearer");
        assertEquals(new Cell(1, 2), at.get("side"));
    }

    @Test
    void aQuestStandsBehindAllItComesAfter() {
        var at = QuestMapLayout.of(quests("a", "b < a", "x", "both < b x", "after < both a"), 4);
        assertEquals(2, at.get("both").column());
        assertEquals(3, at.get("after").column());
    }

    @Test
    void questsOnTheirOwnFillRowsUnderneath() {
        var at = QuestMapLayout.of(quests("l1", "a", "b < a", "l2", "l3", "gone < nobody"), 2);
        assertEquals(new Cell(0, 1), at.get("l1"));
        assertEquals(new Cell(1, 1), at.get("l2"));
        assertEquals(new Cell(0, 2), at.get("l3"));
        assertEquals(new Cell(1, 2), at.get("gone"));
    }

    @Test
    void aBranchIsShownWithItsWaysOverToOthers() {
        var all = new QuestBranches(List.of(new Quest("a", "smith", List.of(), true), new Quest("b", "smith", List.of("a"), false),
                new Quest("c", "mayor", List.of("b"), false), new Quest("d", "mayor", List.of("c"), false), new Quest("?", "", List.of("d"), false)));
        assertEquals(List.of("c", "d", "?"), all.branches().get("mayor"), "one nothing is known of goes with those before it");
        assertEquals(new QuestBranches.View(Set.of("a", "b"), Set.of("c")), all.view("smith", true));
        assertEquals(new QuestBranches.View(Set.of("c", "d", "?"), Set.of("b")), all.view("mayor", true));
        assertEquals(new QuestBranches.View(Set.of("b"), Set.of("a", "c")), all.view("smith", false), "the last finished one stays, as the way here");
        assertEquals(5, all.view(null, true).own().size());
    }

    @Test
    void circlesAndLongChainsStillGetAPlaceEach() {
        Map<String, List<String>> all = quests("a < c", "b < a", "c < b", "self < self", "d < c");
        for (int i = 0; i < 1500; i++) all.put("q" + i, i == 0 ? List.of() : List.of("q" + (i - 1)));
        var at = QuestMapLayout.of(all, 4);
        assertEquals(all.keySet(), at.keySet());
        assertEquals(all.size(), new HashSet<>(at.values()).size(), "no two in one place");
    }
}
