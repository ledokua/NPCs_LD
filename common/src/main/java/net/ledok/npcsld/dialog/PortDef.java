package net.ledok.npcsld.dialog;

/**
 * A connection point on a node.
 *
 * @param name  unique within the node and direction.
 * @param dir   input or output.
 * @param kind  {@link Kind#FLOW} carries conversation flow; {@link Kind#BOOL} carries a boolean value
 *              (condition results into gates).
 * @param multi whether several edges may attach.
 */
public record PortDef(String name, Direction dir, Kind kind, boolean multi) {
    public enum Direction { IN, OUT }
    public enum Kind { FLOW, BOOL }

    public static PortDef flowIn(String name) { return new PortDef(name, Direction.IN, Kind.FLOW, true); }
    public static PortDef flowOut(String name) { return new PortDef(name, Direction.OUT, Kind.FLOW, false); }
    public static PortDef flowOutMulti(String name) { return new PortDef(name, Direction.OUT, Kind.FLOW, true); }
    public static PortDef boolIn(String name, boolean multi) { return new PortDef(name, Direction.IN, Kind.BOOL, multi); }
    public static PortDef boolOut(String name) { return new PortDef(name, Direction.OUT, Kind.BOOL, true); }

    /** Standard port names shared by node types. */
    public static final String IN = "in";
    public static final String OUT = "out";
    public static final String NEXT = "next";
    public static final String OPTIONS = "options";
    public static final String TRUE = "true";
    public static final String FALSE = "false";
    public static final String VALUE = "value";
    public static final String INPUTS = "inputs";
    public static final String SUCCESS = "success";
    public static final String TIMEOUT = "timeout";
}
