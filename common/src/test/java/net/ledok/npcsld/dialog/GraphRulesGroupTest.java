package net.ledok.npcsld.dialog;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.node.InputPinNode;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.ledok.npcsld.dialog.node.OutputPinNode;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Groups are middlemen for the option-wiring rules: a dialog's options port may run through a group's
 * pins to the option nodes inside (or the other way around) without tripping the errors meant for
 * wiring options to something that is not an option.
 */
class GraphRulesGroupTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static List<GraphValidator.Problem> optionProblems(DialogGraph g) {
        return GraphValidator.validate(g).stream()
                .filter(p -> p.severity() == GraphValidator.Severity.ERROR)
                .filter(p -> p.message().contains("options")).toList();
    }

    /** dialog.options → group pin → option inside: legal in both graphs. */
    @Test
    void optionsThroughGroupInputPinIsLegal() {
        DialogGraph inner = new DialogGraph(Optional.empty(), List.of(
                new InputPinNode(GraphNode.Common.of("in_2")),
                OptionNode.of("option_7", Component.literal("yes"))),
                List.of(Edge.of("in_2", PortDef.OUT, "option_7", PortDef.IN)),
                List.of());
        DialogGraph outer = new DialogGraph(Optional.empty(), List.of(
                DialogNode.of("dialog_1", Component.literal("hi")),
                new GroupNode(GraphNode.Common.of("group_1"), "Group", inner)),
                List.of(Edge.of("dialog_1", PortDef.OPTIONS, "group_1", "in_2")),
                List.of(EntryEdge.of("dialog_1")));
        assertTrue(optionProblems(outer).isEmpty(), () -> "unexpected: " + optionProblems(outer));
    }

    /** dialog inside a group, options → output pin → option outside: legal in both graphs. */
    @Test
    void optionsThroughGroupOutputPinIsLegal() {
        DialogGraph inner = new DialogGraph(Optional.empty(), List.of(
                DialogNode.of("dialog_in", Component.literal("hi")),
                new OutputPinNode(GraphNode.Common.of("out"))),
                List.of(Edge.of("dialog_in", PortDef.OPTIONS, "out", PortDef.IN)),
                List.of());
        DialogGraph outer = new DialogGraph(Optional.empty(), List.of(
                new GroupNode(GraphNode.Common.of("group_1"), "Group", inner),
                OptionNode.of("option_1", Component.literal("yes"))),
                List.of(Edge.of("group_1", "out", "option_1", PortDef.IN)),
                List.of(EntryEdge.of("group_1")));
        assertTrue(optionProblems(outer).isEmpty(), () -> "unexpected: " + optionProblems(outer));
    }

    /** The rules still bite through the boundary: options into a group whose pin feeds a dialog. */
    @Test
    void optionsIntoGroupFeedingDialogStillErrors() {
        DialogGraph inner = new DialogGraph(Optional.empty(), List.of(
                new InputPinNode(GraphNode.Common.of("in")),
                DialogNode.of("dialog_in", Component.literal("not an option"))),
                List.of(Edge.of("in", PortDef.OUT, "dialog_in", PortDef.IN)),
                List.of());
        DialogGraph outer = new DialogGraph(Optional.empty(), List.of(
                DialogNode.of("dialog_1", Component.literal("hi")),
                new GroupNode(GraphNode.Common.of("group_1"), "Group", inner)),
                List.of(Edge.of("dialog_1", PortDef.OPTIONS, "group_1", "in")),
                List.of(EntryEdge.of("dialog_1")));
        assertFalse(optionProblems(outer).isEmpty(), "options feeding a dialog through a group must still error");
    }

    /** Direct mis-wiring is unchanged: plain flow into an option node errors. */
    @Test
    void plainFlowIntoOptionStillErrors() {
        DialogGraph g = new DialogGraph(Optional.empty(), List.of(
                DialogNode.of("dialog_1", Component.literal("hi")),
                OptionNode.of("option_1", Component.literal("yes"))),
                List.of(Edge.of("dialog_1", PortDef.NEXT, "option_1", PortDef.IN)),
                List.of(EntryEdge.of("dialog_1")));
        assertFalse(optionProblems(g).isEmpty(), "dialog.next into an option must still error");
    }
}
