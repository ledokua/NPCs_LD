package net.ledok.npcsld.client.quest;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Many quests in parts one can take in: by whom they come from, or by the name their maker gave the branch. A map shows
 * one branch at a time, with the first quests of others that it joins as ways over to them.
 */
public final class QuestBranches {
    /** @param branch empty for a quest nothing is known of: it goes with what it comes after */
    public record Quest(String id, String branch, List<String> after, boolean done) {}

    /** @param own quests of the branch, {@code beside} those of other branches joined to them */
    public record View(Set<String> own, Set<String> beside) {
        public boolean contains(String id) { return own.contains(id) || beside.contains(id); }
    }

    private final Map<String, Quest> quests = new LinkedHashMap<>();
    private final Map<String, String> branchOf = new LinkedHashMap<>();
    private final Map<String, List<String>> branches = new LinkedHashMap<>();

    public QuestBranches(Collection<Quest> all) {
        for (Quest q : all) quests.put(q.id(), q);
        for (String id : quests.keySet()) branches.computeIfAbsent(resolve(id, new HashSet<>()), k -> new ArrayList<>()).add(id);
    }

    private String resolve(String id, Set<String> way) {
        String known = branchOf.get(id);
        if (known != null) return known;
        Quest q = quests.get(id);
        String at = q.branch();
        if (at.isEmpty() && way.add(id)) {
            for (String a : q.after()) if (at.isEmpty() && quests.containsKey(a)) at = resolve(a, way);
        }
        branchOf.put(id, at);
        return at;
    }

    /** Branch → its quests, in the order they came. */
    public Map<String, List<String>> branches() { return branches; }
    public String branchOf(String id) { return branchOf.getOrDefault(id, ""); }

    /**
     * @param branch   null for all of them at once
     * @param finished false leaves out what is behind the player, but for the last ones before what is not
     */
    public View view(String branch, boolean finished) {
        Set<String> own = new LinkedHashSet<>(), beside = new LinkedHashSet<>();
        for (String id : branch == null ? quests.keySet() : branches.getOrDefault(branch, List.of())) {
            if (finished || !quests.get(id).done()) own.add(id);
        }
        for (Quest q : quests.values()) {
            for (String a : q.after()) {
                if (!quests.containsKey(a)) continue;
                if (own.contains(q.id()) && !own.contains(a)) beside.add(a);
                if (own.contains(a) && !own.contains(q.id()) && (finished || !q.done())) beside.add(q.id());
            }
        }
        return new View(own, beside);
    }
}
