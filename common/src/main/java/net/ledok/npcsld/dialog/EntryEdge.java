package net.ledok.npcsld.dialog;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Optional;

/**
 * An entry point: a wire from the graph's Entry box to a node. Several entries may exist; conditions are
 * expressed by wiring through condition / gate nodes, and the runtime starts at the reachable candidate with the
 * highest {@link net.ledok.npcsld.dialog.node.DialogNode#priority()} (non-dialog candidates count as 0).
 */
public record EntryEdge(String target, Optional<String> comment) {
    public static final Codec<EntryEdge> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("target").forGetter(EntryEdge::target),
            Codec.STRING.optionalFieldOf("comment").forGetter(EntryEdge::comment)
    ).apply(i, EntryEdge::new));

    public static EntryEdge always(String target) {
        return new EntryEdge(target, Optional.empty());
    }

    public static EntryEdge of(String target) { return always(target); }
}
