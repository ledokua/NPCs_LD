package net.ledok.npcsld.dialog;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/** Editor position of a node; purely presentational, round-tripped so hand-edits don't lose layout. */
public record NodePos(float x, float y) {
    public static final NodePos ZERO = new NodePos(0, 0);
    public static final Codec<NodePos> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.FLOAT.fieldOf("x").forGetter(NodePos::x),
            Codec.FLOAT.fieldOf("y").forGetter(NodePos::y)
    ).apply(i, NodePos::new));
}
