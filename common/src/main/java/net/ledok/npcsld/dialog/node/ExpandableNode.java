package net.ledok.npcsld.dialog.node;

import net.ledok.npcsld.dialog.PortDef;

/**
 * A node the editor can grow. Such a node always shows one spare port past its real ones; wiring that spare
 * turns it into a real slot and a fresh spare appears after it, and dropping the wire off the last slot
 * shrinks it again. {@link RandomNode}, {@link SplitNode} and {@link MergeNode} all behave this way, so the
 * editor handles them through this interface instead of naming each type.
 */
public interface ExpandableNode {
    /** How many real slots exist right now; never below 1. */
    int slots();

    /** Port name of slot {@code index}. Index {@link #slots()} names the spare. */
    String slotPort(int index);

    /** Which side of the node the slots sit on. */
    PortDef.Direction slotDirection();

    /** A copy with exactly {@code slots} real slots, keeping the settings of the ones that survive. */
    GraphNode withSlots(int slots);

    /** The spare port: drawn as a ⊕ and not counted as a real slot. */
    default String sparePort() { return slotPort(slots()); }

    default GraphNode grown() { return withSlots(slots() + 1); }
}
