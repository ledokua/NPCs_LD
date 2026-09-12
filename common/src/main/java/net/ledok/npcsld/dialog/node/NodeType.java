package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.MapCodec;
import net.ledok.npcsld.dialog.PortDef;

import java.util.List;

/**
 * A kind of node: its codec and its port layout. Ports are fixed per type (v1); node types with variable ports
 * can override {@link GraphNode#ports()}.
 */
public record NodeType<T extends GraphNode>(MapCodec<T> codec, List<PortDef> ports) {}
