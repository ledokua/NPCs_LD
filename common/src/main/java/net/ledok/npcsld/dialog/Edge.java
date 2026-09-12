package net.ledok.npcsld.dialog;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * A directed connection {@code (fromNode, fromPort) → (toNode, toPort)}. {@code points} are optional reroute
 * waypoints (editor layout only, in graph units); two edges with the same endpoints are the same connection.
 */
public record Edge(String fromNode, String fromPort, String toNode, String toPort, List<NodePos> points) {
    public static final Codec<Edge> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("from").forGetter(Edge::fromNode),
            Codec.STRING.optionalFieldOf("from_port", PortDef.NEXT).forGetter(Edge::fromPort),
            Codec.STRING.fieldOf("to").forGetter(Edge::toNode),
            Codec.STRING.optionalFieldOf("to_port", PortDef.IN).forGetter(Edge::toPort),
            NodePos.CODEC.listOf().optionalFieldOf("points", List.of()).forGetter(Edge::points)
    ).apply(i, Edge::new));

    public Edge {
        points = List.copyOf(points);
    }

    public Edge(String fromNode, String fromPort, String toNode, String toPort) {
        this(fromNode, fromPort, toNode, toPort, List.of());
    }

    public static Edge flow(String from, String to) {
        return new Edge(from, PortDef.NEXT, to, PortDef.IN);
    }

    public static Edge of(String from, String fromPort, String to, String toPort) {
        return new Edge(from, fromPort, to, toPort);
    }

    public boolean sameEndpoints(Edge o) {
        return fromNode.equals(o.fromNode) && fromPort.equals(o.fromPort) && toNode.equals(o.toNode) && toPort.equals(o.toPort);
    }

    public Edge withPoints(List<NodePos> pts) {
        return new Edge(fromNode, fromPort, toNode, toPort, pts);
    }

    public Edge withPointInserted(int index, NodePos p) {
        List<NodePos> l = new ArrayList<>(points);
        l.add(Math.max(0, Math.min(index, l.size())), p);
        return withPoints(l);
    }

    public Edge withPoint(int index, NodePos p) {
        List<NodePos> l = new ArrayList<>(points);
        l.set(index, p);
        return withPoints(l);
    }

    public Edge withoutPoint(int index) {
        List<NodePos> l = new ArrayList<>(points);
        l.remove(index);
        return withPoints(l);
    }
}
