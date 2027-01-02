package net.ledok.npcsld.dialog.node;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.action.ActionTypes;

import java.util.List;
import java.util.Optional;

/** Executes its actions in order when flow passes through, then continues via {@code next}. */
public final class ActionNode extends GraphNode {
    /**
     * One list entry: the action plus an optional display title (for the editor's list). Untitled entries
     * encode as the bare action object, so files from before titles existed load and save unchanged.
     */
    public record Entry(Optional<String> title, Action action) {
        private static final Codec<Entry> FULL = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.optionalFieldOf("title").forGetter(Entry::title),
                Action.CODEC.fieldOf("action").forGetter(Entry::action)
        ).apply(i, Entry::new));

        public static final Codec<Entry> CODEC = Codec.either(FULL, Action.CODEC).xmap(
                e -> e.map(entry -> entry, action -> new Entry(Optional.empty(), action)),
                e -> e.title().isPresent() ? Either.left(e) : Either.right(e.action()));

        public static Entry of(Action action) { return new Entry(Optional.empty(), action); }

        /** What the editor's list shows: the title, or the action's type name. */
        public String label() {
            return title.orElseGet(() -> ActionTypes.REGISTRY.idOf(action.type()).getPath().replace('_', ' '));
        }

        public Entry withTitle(Optional<String> title) { return new Entry(title, action); }
        public Entry withAction(Action action) { return new Entry(title, action); }
    }

    public static final MapCodec<ActionNode> CODEC = noticingGaps(RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            Entry.CODEC.listOf().fieldOf("actions").forGetter(n -> n.entries)
    ).apply(i, ActionNode::new)));

    private final List<Entry> entries;

    public ActionNode(Common common, List<Entry> entries) {
        super(common);
        this.entries = List.copyOf(entries);
    }

    public static ActionNode of(String id, Action... actions) {
        return new ActionNode(Common.of(id), List.of(actions).stream().map(Entry::of).toList());
    }

    /** Builder from bare actions (all untitled). */
    public static ActionNode ofActions(Common common, List<Action> actions) {
        return new ActionNode(common, actions.stream().map(Entry::of).toList());
    }

    public List<Entry> entries() { return entries; }

    /** The actions alone, in order (titles dropped) — what the runtime executes. */
    public List<Action> actions() {
        return entries.stream().map(Entry::action).toList();
    }

    /** Highest permission any contained action needs. */
    public int requiredPermissionLevel() {
        return entries.stream().mapToInt(e -> e.action().requiredPermissionLevel()).max().orElse(0);
    }

    @Override
    public NodeType<?> type() { return NodeTypes.ACTION; }

    @Override
    public ActionNode withPos(NodePos pos) {
        return new ActionNode(common.withPos(pos), entries);
    }

    @Override
    public ActionNode withId(String id) {
        return new ActionNode(common.withId(id), entries);
    }
}
