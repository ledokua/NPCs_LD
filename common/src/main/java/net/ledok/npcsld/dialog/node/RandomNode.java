package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.List;

/**
 * Picks one of its outputs at random, weighted. Outputs are {@code out1..outN}; the editor always shows one
 * spare output, and wiring it adds a new weighted slot (like a group's rails). Unwired outputs are ignored
 * at runtime.
 */
public final class RandomNode extends GraphNode implements ExpandableNode {
    public static final MapCodec<RandomNode> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            Codec.DOUBLE.listOf().optionalFieldOf("weights", List.of(1.0, 1.0)).forGetter(RandomNode::weights)
    ).apply(i, RandomNode::new));

    private final List<Double> weights;

    public RandomNode(Common common, List<Double> weights) {
        super(common);
        this.weights = List.copyOf(weights);
    }

    public static RandomNode of(String id) {
        return new RandomNode(Common.of(id), List.of(1.0, 1.0));
    }

    public List<Double> weights() { return weights; }

    public RandomNode withWeights(List<Double> weights) { return new RandomNode(common, weights); }

    public RandomNode withWeight(int index, double weight) {
        List<Double> next = new ArrayList<>(weights);
        if (index >= 0 && index < next.size()) next.set(index, Math.max(0, weight));
        return new RandomNode(common, next);
    }

    public static String portName(int index) { return "out" + (index + 1); }

    @Override public int slots() { return weights.size(); }
    @Override public String slotPort(int index) { return portName(index); }
    @Override public PortDef.Direction slotDirection() { return PortDef.Direction.OUT; }

    /** Resize, keeping the weights that survive and giving any new slot the default weight of 1. */
    @Override
    public RandomNode withSlots(int slots) {
        int n = Math.max(1, slots);
        List<Double> next = new ArrayList<>(weights.subList(0, Math.min(n, weights.size())));
        while (next.size() < n) next.add(1.0);
        return new RandomNode(common, next);
    }

    /** One flow input plus every weighted output — and one spare, which the editor turns into a new slot. */
    @Override
    public List<PortDef> ports() {
        List<PortDef> out = new ArrayList<>();
        out.add(PortDef.flowIn(PortDef.IN));
        for (int i = 0; i <= weights.size(); i++) out.add(PortDef.flowOut(portName(i)));
        return out;
    }

    /** Weight of an output by port name (the spare and unknown ports weigh 1). */
    public double weightOf(String port) {
        if (port.startsWith("out")) {
            try {
                int i = Integer.parseInt(port.substring(3)) - 1;
                if (i >= 0 && i < weights.size()) return weights.get(i);
            } catch (NumberFormatException ignored) {}
        }
        return 1;
    }

    /** Pick a connected output port at random by weight, or null when nothing is wired. */
    public static String pick(RandomNode node, List<String> connectedPorts, RandomSource random) {
        double total = 0;
        for (String p : connectedPorts) total += node.weightOf(p);
        if (total <= 0 || connectedPorts.isEmpty()) return null;
        double r = random.nextDouble() * total;
        for (String p : connectedPorts) {
            r -= node.weightOf(p);
            if (r <= 0) return p;
        }
        return connectedPorts.get(connectedPorts.size() - 1);
    }

    @Override
    public NodeType<?> type() { return NodeTypes.RANDOM; }

    @Override
    public RandomNode withPos(NodePos pos) { return new RandomNode(common.withPos(pos), weights); }

    @Override
    public RandomNode withId(String id) { return new RandomNode(common.withId(id), weights); }
}
