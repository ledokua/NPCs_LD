package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.util.Parse;
import net.ledok.npcsld.client.dialog.DialogStyles;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.EntryEdge;
import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.action.ActionType;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.ConditionType;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.ledok.npcsld.dialog.node.ActionNode;
import net.ledok.npcsld.dialog.node.ConditionNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.GateNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.ledok.npcsld.dialog.node.GroupNode;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.ledok.vectorlib.client.canvas.CanvasRenderContext;
import net.ledok.vectorlib.client.canvas.Rect;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.text.MarkdownText;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.Dropdown;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;
import net.ledok.vectorlib.client.canvas.widget.Stack;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.ledok.vectorlib.client.canvas.widget.Widget;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Right-hand panel editing whatever is selected: a node's fields, the entry edges, or the graph itself.
 * Edits are applied to the model immediately (each an undo step); the panel is rebuilt on selection changes
 * and on external model changes, but not on its own edits (so text fields keep focus).
 */
public final class Inspector extends Widget {
    private final EditorModel model;
    private final GraphView view;
    private final ScrollPanel scroll;
    private final Stack stack = Stack.vertical().spacing(4).padding(6);
    private boolean applying;

    /** The unit chosen for the Wait node at this path; another node gets the one that fits its length. */
    private WaitUnit waitUnit;
    private String waitUnitOf;

    /** What is shown. */
    private String nodeId;        // selected node, or null
    private boolean entries;      // entry-edge mode

    public Inspector(EditorModel model, GraphView view, float width, float height) {
        super(width, height);
        this.model = model;
        this.view = view;
        this.scroll = new ScrollPanel(width, height, stack);
        model.onChange(() -> { if (!applying) rebuildContent(); });
        rebuildContent();
    }

    public void showNode(String id) { if (!id.equals(nodeId)) waitUnitOf = null; nodeId = id; entries = false; rebuildContent(); }
    public void showEntries() { nodeId = null; entries = true; rebuildContent(); }
    public void showNothing() { if (nodeId == null && !entries) return; nodeId = null; entries = false; rebuildContent(); }

    /** The node currently being edited, or null. */
    public @org.jetbrains.annotations.Nullable String shownNode() { return nodeId; }

    /** True when there is something to show (a node, several nodes, or the entry edges). */
    public boolean hasContent() { return view.selection().size() <= 1 && (entries || (nodeId != null && model.graph().node(nodeId) != null)); }

    @Override
    public Rect bounds() { return new Rect(0, 0, width, height); }

    @Override
    protected void rebuild() {
        add(Shapes.rect(0, 0, width, height).fill(0xFF262626).stroke(Stroke.of(0xFF404040, 1)));
        scroll.size(width, height);
        add(scroll);
    }

    @Override
    public void onHoverChanged(boolean hovered) { this.hovered = hovered; } // no refresh: keep the content

    @Override
    public void onFocusChanged(boolean focused) { this.focused = focused; }

    @Override
    protected void draw(CanvasRenderContext ctx) {
        super.draw(ctx);
    }

    // ---------------------------------------------------------------- content

    private float inner() { return width - 12 - 6; }

    private void rebuildContent() {
        stack.clear();
        model.breakCoalescing();
        if (view.selection().size() > 1) {
            // nothing to edit for a multi-selection; the panel stays hidden
        } else if (entries) {
            buildEntries();
        } else if (nodeId != null && model.graph().node(nodeId) != null) {
            buildNode(model.graph().node(nodeId));
        }
        stack.layout();
        scroll.scrollTo(0);
        if (onContentChanged != null) onContentChanged.run();
    }

    private Runnable onContentChanged;
    /** Called after the panel rebuilt; the screen uses it to show/hide the panel. */
    public void onContentChanged(Runnable r) { onContentChanged = r; }

    /** Undo-coalescing key for the text field currently being typed into (null = none). */
    private Object typingKey;

    private void apply(UnaryOperator<DialogGraph> change) {
        applying = true;
        try { model.edit(change.apply(model.graph()), typingKey); } finally { applying = false; }
    }

    private void applyNode(UnaryOperator<GraphNode> change) {
        GraphNode n = model.graph().node(nodeId);
        if (n != null) apply(g -> g.withNode(change.apply(n)));
    }

    // ---------------------------------------------------------------- pieces

    private void title(String text) { stack.item(TextNode.of(text).color(0xFFFFFFFF).shadow(true)); }
    private void note(String text) { stack.item(TextNode.of(text).color(0xFF909090).scale(0.75f).maxWidth((int) inner())); }
    private void label(String text) { stack.item(TextNode.of(text).color(0xFFB0B0B0).scale(0.8f)); }

    /** A text field whose keystrokes coalesce into one undo step until it loses focus. */
    private TextField text(String label, String value, Consumer<String> onChange) {
        label(label);
        Object key = new Object();
        TextField f = new TextField(inner(), value, null) {
            @Override
            public void onFocusChanged(boolean focused) {
                super.onFocusChanged(focused);
                if (!focused) model.breakCoalescing();
            }
        };
        f.onChange(s -> { if (onChange != null) { typingKey = key; try { onChange.accept(s); } finally { typingKey = null; } } });
        f.size(inner(), 16);
        stack.item(f);
        return f;
    }

    private void number(String label, String value, Consumer<String> onChange) {
        text(label, value, onChange).filter(s -> s.isEmpty() || s.matches("-?\\d*\\.?\\d*"));
    }

    private void toggle(String label, boolean value, Consumer<Boolean> onChange) {
        stack.item(net.ledok.vectorlib.client.canvas.widget.Toggle.of(inner(), label, value, onChange));
    }

    private <T> Dropdown<T> dropdown(String label, List<T> options, T selected, Function<T, String> labeler, Consumer<T> onSelect) {
        label(label);
        Dropdown<T> d = new Dropdown<>(inner(), options, selected, t -> Component.literal(labeler.apply(t)), onSelect);
        d.size(inner(), 16);
        stack.item(d);
        return d;
    }

    private Button button(String label, Runnable r) {
        Button b = Button.of(inner(), label, r);
        b.size(inner(), 16);
        stack.item(b);
        return b;
    }

    /**
     * Text components edit as a Markdown line (see {@link MarkdownText}) with a button opening the rich text editor;
     * components Markdown cannot express (translation keys, click events…) fall back to JSON.
     */
    private void component(String label, Supplier<Component> current, Consumer<Component> onChange) {
        component(label, current, net.ledok.npcsld.util.PlaceholderCatalog.Scope.DIALOG, null, onChange);
    }

    /**
     * @param scope what the text is, for the text editor's placeholder menu and preview (an option stays one line).
     * @param home  the node the text belongs to, when a styled dialog or bubble shows it: the editor previews that panel.
     */
    private void component(String label, Supplier<Component> current, net.ledok.npcsld.util.PlaceholderCatalog.Scope scope,
                           @org.jetbrains.annotations.Nullable StyledPreview.Home home, Consumer<Component> onChange) {
        Component value = current.get();
        Optional<String> markdown = MarkdownText.serialize(value);
        if (markdown.isPresent()) {
            text(label, markdown.get(), s -> onChange.accept(MarkdownText.parse(s)));
            button("✎ open text editor", () -> {
                VectorCanvas c = canvas();
                if (c != null) TextEditor.open(c, "Edit " + label, current.get(), scope, home,
                        comp -> { applyingEditor(comp, onChange); });
            });
            extractButton(label, current, onChange);
        } else {
            text(label + " (JSON text component)", Forms.toJson(ComponentSerialization.CODEC, value),
                    s -> Forms.fromJson(ComponentSerialization.CODEC, s).ifPresent(onChange));
        }
    }

    /**
     * FTB-Quests-style extraction, made explicit: write the typed text as one Markdown value (formatting, headings,
     * newlines and {@code {npc}}-style placeholders kept raw) into {@code config/npcs_ld/lang/en_us.json} under a key
     * derived from the dialog and node ids, and swap the field to {@code {t:key}}. Copy that file to
     * {@code uk_ua.json} (etc.) and translate the values — placeholders and formatting keep working there.
     */
    private void extractButton(String label, Supplier<Component> current, Consumer<Component> onChange) {
        button("⇢ extract to lang key", () -> {
            Component value = current.get();
            String raw = MarkdownText.serialize(value).orElseGet(() -> MarkdownText.escape(value.getString())).trim();
            if (raw.isEmpty() || raw.matches("\\{t:[^}]+}")) return; // nothing to extract, or already a key
            String key = langKey(model.id(), model.path(), nodeId, label);
            net.ledok.npcsld.network.DialogNetwork.INSTANCE.sendToServer(
                    new net.ledok.npcsld.network.EditorPayloads.ExtractLang(key, raw));
            applyingEditor(Component.literal("{t:" + key + "}"), onChange);
        });
    }

    /** {@code <dialog ns>.<dialog path>.<groups>.<node id>}, sanitized to lang-key characters. Ids repeat from one group to the next. */
    static String langKey(ResourceLocation dialog, List<String> groups, String nodeId, String label) {
        String base = dialog.getNamespace() + "." + dialog.getPath() + "." + String.join(".", groups) + "." + nodeId
                + (label.equals("text") ? "" : "." + label);
        return base.replaceAll("[^A-Za-z0-9_.]", ".").replaceAll("\\.{2,}", ".");
    }

    /** Apply a text-editor result as a normal (rebuilding) edit. */
    private void applyingEditor(Component comp, Consumer<Component> onChange) {
        onChange.accept(comp);
        rebuildContent();
    }

    private void common(GraphNode n) {
        title(NodeFactory.labelOf(n.type()) + " node");
        TextField id = text("id", n.id(), null);
        id.onSubmit(() -> {
            String old = nodeId;
            applying = true;
            try { if (model.renameNode(old, id.text())) { nodeId = id.text(); view.selectIds(List.of(nodeId)); } else id.text(old); }
            finally { applying = false; }
        });
        note("press Enter to rename (edges follow)");
        text("comment", n.comment().orElse(""), s -> applyNode(x -> withComment(x, s)));
    }

    private static String waitNote(int ticks, boolean cut) {
        return (cut ? "§cA wait is at most " + WaitUnit.MAX + " ticks (1 hour); for longer, put several in a row.§r " : "")
                + ticks + " ticks (~" + String.format(java.util.Locale.ROOT, "%.1f", ticks / 20f)
                + "s). In a conversation the pause runs server-side; in an ambient dialog it paces the bubbles.";
    }

    private static GraphNode withComment(GraphNode n, String c) {
        GraphNode.Common common = n.common().withComment(c.isBlank() ? null : c);
        return switch (n) {
            case DialogNode d -> new DialogNode(common, d.text(), d.speaker(), d.style(), d.presentation(), d.priority(), d.autoContinue(), d.highlight());
            case OptionNode o -> new OptionNode(common, o.text(), o.lockMode());
            case ConditionNode cn -> new ConditionNode(common, cn.condition());
            case ActionNode a -> new ActionNode(common, a.entries());
            case GateNode g -> new GateNode(common, g.mode());
            case net.ledok.npcsld.dialog.node.WaitNode w -> new net.ledok.npcsld.dialog.node.WaitNode(common, w.ticks());
            case net.ledok.npcsld.dialog.node.WaitForNode wf -> new net.ledok.npcsld.dialog.node.WaitForNode(common, wf.conditions(), wf.mode(), wf.timeoutTicks(), wf.abandonRadius(), wf.showProgress(), wf.progressLabel());
            case net.ledok.npcsld.dialog.node.RandomNode r -> new net.ledok.npcsld.dialog.node.RandomNode(common, r.weights());
            case net.ledok.npcsld.dialog.node.SplitNode sp -> new net.ledok.npcsld.dialog.node.SplitNode(common, sp.exits());
            case net.ledok.npcsld.dialog.node.MergeNode mg -> new net.ledok.npcsld.dialog.node.MergeNode(common, mg.inputs());
            case net.ledok.npcsld.dialog.node.NoteNode nn -> new net.ledok.npcsld.dialog.node.NoteNode(common, nn.text());
            case net.ledok.npcsld.dialog.node.BubbleNode b -> new net.ledok.npcsld.dialog.node.BubbleNode(common, b.text(), b.duration(), b.range(), b.style(), b.seeThrough());
            case net.ledok.npcsld.dialog.node.PassiveEntryNode p -> new net.ledok.npcsld.dialog.node.PassiveEntryNode(common, p.restartDelay());
            case GroupNode gr -> new GroupNode(common, gr.title(), gr.graph());
            case net.ledok.npcsld.dialog.node.InputPinNode ip -> new net.ledok.npcsld.dialog.node.InputPinNode(common, ip.kind());
            case net.ledok.npcsld.dialog.node.OutputPinNode op -> new net.ledok.npcsld.dialog.node.OutputPinNode(common, op.kind());
            case net.ledok.npcsld.dialog.node.QuestStartNode q -> new net.ledok.npcsld.dialog.node.QuestStartNode(common, q.quest(), q.about(), q.rules(), q.stage());
            case net.ledok.npcsld.dialog.node.QuestStepNode q -> new net.ledok.npcsld.dialog.node.QuestStepNode(common, q.quest(), q.step(), q.back(), q.stage());
            case net.ledok.npcsld.dialog.node.QuestEndNode q -> new net.ledok.npcsld.dialog.node.QuestEndNode(common, q.quest(), q.ending());
            case net.ledok.npcsld.dialog.node.QuestFailNode q -> new net.ledok.npcsld.dialog.node.QuestFailNode(common, q.quest(), q.text(), q.reputation());
            default -> n;
        };
    }

    // ---------------------------------------------------------------- node forms

    private void buildNode(GraphNode n) {
        common(n);
        switch (n) {
            case DialogNode d -> {
                component("text", () -> ((DialogNode) model.graph().node(nodeId)).text(), net.ledok.npcsld.util.PlaceholderCatalog.Scope.DIALOG,
                        new StyledPreview.Home(StyledPreview.Kind.DIALOG, d.id(), model::graph),
                        c -> applyNode(x -> ((DialogNode) x).withText(c)));
                // Like the other texts, so a translatable speaker from a JSON file keeps its JSON form instead of being
                // baked to this client's language.
                component("speaker", () -> ((DialogNode) model.graph().node(nodeId)).speaker().orElse(Component.empty()),
                        net.ledok.npcsld.util.PlaceholderCatalog.Scope.OPTION, null,
                        c -> applyNode(x -> ((DialogNode) x).withSpeaker(c.getString().isBlank() ? Optional.empty() : Optional.of(c))));
                note("speaker: empty = the NPC's name");
                List<String> styles = new ArrayList<>();
                styles.add("(NPC default)");
                DialogStyles.get().all().keySet().stream().map(ResourceLocation::toString).sorted().forEach(styles::add);
                dropdown("style", styles, d.style().map(ResourceLocation::toString).orElse("(NPC default)"), s -> s,
                        s -> applyNode(x -> ((DialogNode) x).withStyle(
                                s.startsWith("(") ? Optional.empty() : Optional.ofNullable(ResourceLocation.tryParse(s)))));
                List<String> pres = new java.util.ArrayList<>(List.of("(style default)"));
                pres.addAll(DialogNode.PRESENTATIONS);
                dropdown("presentation", pres, d.presentation().orElse("(style default)"), s -> s,
                        s -> applyNode(x -> ((DialogNode) x).withPresentation(s.startsWith("(") ? Optional.empty() : Optional.of(s))));
                note("screen and world anchored hold the player still; in world lets them keep walking and is "
                        + "answered by clicking the bubble (Esc leaves, Enter continues); pinned hovers on the HUD "
                        + "and takes no keys — advance it with auto-continue or a Wait For node; with auto-continue and a "
                        + "screen open, a left click finishes the typing, then continues.");
                number("continue by itself after (ticks, 0 = never)", String.valueOf(d.autoContinue()),
                        s -> applyNode(x -> ((DialogNode) x).withAutoContinue(Parse.intOr(s, d.autoContinue()))));
                note("20 ticks = 1 second. The count starts once the text has finished typing, and only runs "
                        + "on a line with no option the player could still pick.");
                resourceField("highlight a screen part", d.highlight().orElse(""), List.of("@ui_parts"),
                        s -> applyNode(x -> ((DialogNode) x).withHighlight(s.isBlank() ? Optional.empty() : Optional.of(s.trim()))));
                note("While this line shows, that part of the open screen is spotlighted: the rest dims and the part "
                        + "glows. Mods name their parts (e.g. eden_ld:hub/tab/mail); use it on pinned lines, which leave "
                        + "the screen visible. A Wait For on \"screen part shown\" checks the player opened it.");
                java.util.Set<String> starts = entryCandidates();
                if (starts.contains(d.id()) && starts.size() > 1) {
                    number("entry priority (higher wins)", String.valueOf(d.priority()), s -> applyNode(x -> ((DialogNode) x).withPriority(Parse.intOr(s, d.priority()))));
                }
            }
            case OptionNode o -> {
                component("text", () -> ((OptionNode) model.graph().node(nodeId)).text(), net.ledok.npcsld.util.PlaceholderCatalog.Scope.OPTION,
                        new StyledPreview.Home(StyledPreview.Kind.OPTION, o.id(), model::graph),
                        c ->applyNode(x -> new OptionNode(x.common(), c, o.lockMode())));
                note("Options are offered top to bottom by their position on the canvas.");
                boolean gated = model.graph().incoming(o.id(), net.ledok.npcsld.dialog.PortDef.IN).stream()
                        .map(e -> model.graph().node(e.fromNode())).anyMatch(n2 -> n2 instanceof ConditionNode || n2 instanceof GateNode);
                if (gated) {
                    dropdown("when its condition fails", List.of(OptionNode.LockMode.HIDE, OptionNode.LockMode.DISABLE), o.lockMode(),
                            m -> m == OptionNode.LockMode.HIDE ? "hide option" : "show disabled",
                            m -> applyNode(x -> new OptionNode(x.common(), ((OptionNode) x).text(), m)));
                } else {
                    note("To gate this option, wire it through a Condition or Gate node from the dialog's 'options' port.");
                }
            }
            case ConditionNode c -> conditionEditor("condition", c.condition(), nc -> applyNode(x -> new ConditionNode(x.common(), nc)));
            case ActionNode a -> {
                label("actions (run in order · hold ≡ to reorder)");
                actionList = new EntryListWidget<>(inner(), this::currentEntries, this::applyEntries,
                        ActionNode.Entry::label, idx -> openActionEditor(idx), "(no actions)", "actions:reorder");
                stack.item(actionList);
                Button addBtn = button("+ add action ▾", null);
                addBtn.onClick(() -> addActionMenu(addBtn));
            }
            case GateNode g -> dropdown("mode", List.of(GateNode.Mode.values()), g.mode(), m -> m.name(),
                    m -> applyNode(x -> new GateNode(x.common(), m)));
            case net.ledok.npcsld.dialog.node.SplitNode sp -> {
                note("Runs every wired exit, top to bottom. Wiring the spare exit adds another one.");
                note("The branches share one conversation, so only the first to show a line or start a wait "
                        + "keeps it — the rest still run their actions. Best for a row of Action nodes.");
            }
            case net.ledok.npcsld.dialog.node.MergeNode mg -> {
                note("A junction: flow arriving on any input leaves through 'next'. Wiring the spare input "
                        + "adds another one.");
                note("It changes nothing about how the flow runs — inputs already accept several wires. "
                        + "It is here to keep a graph readable when many nodes lead to the same place.");
            }
            case net.ledok.npcsld.dialog.node.RandomNode r -> {
                note("Picks a wired output at random by weight. Wiring the spare output adds a new slot.");
                for (int oi = 0; oi < r.weights().size(); oi++) {
                    int idx = oi;
                    number("weight of out" + (oi + 1), String.valueOf(r.weights().get(oi)),
                            s2 -> applyNode(x -> ((net.ledok.npcsld.dialog.node.RandomNode) x)
                                    .withWeight(idx, Parse.doubleOr(s2, r.weights().get(idx)))));
                }
            }
            case net.ledok.npcsld.dialog.node.NoteNode nn -> {
                text("note text", nn.text().replace("\n", "\\n"),
                        s2 -> applyNode(x -> ((net.ledok.npcsld.dialog.node.NoteNode) x).withText(s2.replace("\\n", "\n"))));
                button("✎ open text editor", () -> {
                    VectorCanvas c = canvas();
                    if (c != null) JsonTextEditor.open(c, "Note — " + nn.id(), nn.text(), s2 -> {
                        applyNode(x -> ((net.ledok.npcsld.dialog.node.NoteNode) x).withText(s2));
                        rebuildContent();
                    });
                });
                note("Editor-only: notes have no ports and are never executed.");
            }
            case net.ledok.npcsld.dialog.node.BubbleNode b -> {
                component("text", () -> ((net.ledok.npcsld.dialog.node.BubbleNode) model.graph().node(nodeId)).text(),
                        net.ledok.npcsld.util.PlaceholderCatalog.Scope.DIALOG,
                        new StyledPreview.Home(StyledPreview.Kind.BUBBLE, b.id(), model::graph),
                        c ->applyNode(x -> ((net.ledok.npcsld.dialog.node.BubbleNode) x).withText(c)));
                number("duration in ticks (0 = from text length)", String.valueOf(b.duration()),
                        s2 -> applyNode(x -> ((net.ledok.npcsld.dialog.node.BubbleNode) x)
                                .withDuration(Math.max(0, Math.min(20 * 60 * 5, Parse.intOr(s2, b.duration()))))));
                number("range in blocks", String.valueOf((int) b.range()),
                        s2 -> applyNode(x -> ((net.ledok.npcsld.dialog.node.BubbleNode) x)
                                .withRange(Math.max(1, Math.min(128, Parse.intOr(s2, (int) b.range()))))));
                List<String> bubbleStyles = new ArrayList<>();
                bubbleStyles.add("(NPC default)");
                DialogStyles.get().all().keySet().stream().map(ResourceLocation::toString).sorted().forEach(bubbleStyles::add);
                dropdown("style", bubbleStyles, b.style().map(ResourceLocation::toString).orElse("(NPC default)"), s2 -> s2,
                        s2 -> applyNode(x -> ((net.ledok.npcsld.dialog.node.BubbleNode) x).withStyle(
                                s2.startsWith("(") ? Optional.empty() : Optional.ofNullable(ResourceLocation.tryParse(s2)))));
                note("The style's 'bubble' section draws it — panel or rounded box, colors, padding, tail, "
                        + "and how far above the head it floats.");
                toggle("show through walls", b.seeThrough(),
                        v -> applyNode(x -> ((net.ledok.npcsld.dialog.node.BubbleNode) x).withSeeThrough(v)));
                note("Shows above the NPC's head — no screen, no options. Wire a condition into 'visible' to "
                        + "show it only to the players it passes for (tested per player); several wires into it "
                        + "all have to pass, so use a Gate for 'any of these'. Players who don't see it "
                        + "lose no time to it: it costs them nothing and swallows the Wait after it.");
            }
            case net.ledok.npcsld.dialog.node.PassiveEntryNode p -> {
                number("restart delay in ticks (only when the chain ends)", String.valueOf(p.restartDelay()),
                        s2 -> applyNode(x -> ((net.ledok.npcsld.dialog.node.PassiveEntryNode) x)
                                .withRestartDelay(Math.max(1, Math.min(72000, Parse.intOr(s2, p.restartDelay()))))));
                note("Where the NPC's idle loop starts — it walks from here on its own, with no player. "
                        + "A dialog with a passive entry is its own ambient dialog: leave the NPC's ambient id empty. "
                        + "The restart delay is only the pause after the chain runs off its last wire; a chain that "
                        + "loops back through a Wait never reaches it. Conditions are tested per listener out here; "
                        + "actions are skipped.");
            }
            case net.ledok.npcsld.dialog.node.WaitNode w -> {
                // Stored in ticks; the dropdown only changes the unit the number is typed in.
                String here = model.pathString() + "/" + n.id();
                WaitUnit unit = here.equals(waitUnitOf) ? waitUnit : WaitUnit.of(w.ticks());
                TextNode about = TextNode.of(waitNote(w.ticks(), false)).color(0xFF909090).scale(0.75f).maxWidth((int) inner());
                number("wait for", unit.show(w.ticks()), s2 -> {
                    int ticks = unit.ticks(s2, w.ticks());
                    applyNode(x -> ((net.ledok.npcsld.dialog.node.WaitNode) x).withTicks(ticks));
                    about.text(waitNote(ticks, unit.tooLong(s2)));
                    stack.layout();
                });
                dropdown("unit", List.of(WaitUnit.values()), unit, WaitUnit::label, u -> {
                    waitUnit = u;
                    waitUnitOf = here;
                    rebuildContent();
                });
                stack.item(about);
            }
            case net.ledok.npcsld.dialog.node.WaitForNode wf -> {
                List<Condition> conds = wf.conditions();
                label(conds.size() > 1 ? "wait until (hold ≡ to reorder)" : "wait until");
                conditionList = new EntryListWidget<>(inner(), this::waitConditions, this::applyWaitConditions,
                        c -> Forms.conditionLabel(c.type()), idx -> openConditionEditor(idx),
                        "(no conditions)", "waitfor:reorder");
                stack.item(conditionList);
                Button addCond = button("+ add condition ▾", null);
                addCond.onClick(() -> addConditionMenu(addCond));
                if (conds.size() > 1) {
                    dropdown("require", List.of(net.ledok.npcsld.dialog.node.WaitForNode.Mode.values()), wf.mode(),
                            m -> m == net.ledok.npcsld.dialog.node.WaitForNode.Mode.ALL
                                    ? "all conditions (at the same time)" : "any one condition",
                            m -> applyNode(x -> ((net.ledok.npcsld.dialog.node.WaitForNode) x).withMode(m)));
                    note("Counting conditions (break blocks, deal damage, cast spells...) each track their own "
                            + "progress since the wait starts, so 'all' means every count reaches its target. "
                            + "Only one key / screen condition can be watched per wait.");
                }
                number("give up after (ticks, 0 = wait forever)", String.valueOf(wf.timeoutTicks()),
                        s2 -> applyNode(x -> ((net.ledok.npcsld.dialog.node.WaitForNode) x)
                                .withTimeoutTicks(Math.max(0, Math.min(net.ledok.npcsld.dialog.node.WaitForNode.MAX_TIMEOUT,
                                        Parse.intOr(s2, wf.timeoutTicks()))))));
                note("Parks the conversation and checks the conditions every few ticks: passing leaves through "
                        + "'success', running out of time through 'timeout'. 20 ticks = 1 second.");
                number("abandon radius in blocks (0 = never)", wf.abandonRadius() == Math.rint(wf.abandonRadius())
                                ? String.valueOf((long) wf.abandonRadius()) : String.valueOf(wf.abandonRadius()),
                        s2 -> applyNode(x -> ((net.ledok.npcsld.dialog.node.WaitForNode) x)
                                .withAbandonRadius(Math.max(0, Math.min(1024, Parse.doubleOr(s2, wf.abandonRadius()))))));
                note("While waiting, a player farther than this from where the conversation started has walked "
                        + "away: the dialog closes quietly. Pinned overlays have no close button, so this is "
                        + "their safety net. Use an npc distance condition instead for a custom 'come back!' branch.");
                toggle("show progress on the dialog", wf.showProgress(),
                        b -> applyNode(x -> ((net.ledok.npcsld.dialog.node.WaitForNode) x).withShowProgress(b)));
                text("progress label (Markdown, e.g. 'Zombies slain'; blank = numbers only)", wf.progressLabel(),
                        s2 -> applyNode(x -> ((net.ledok.npcsld.dialog.node.WaitForNode) x).withProgressLabel(s2)));
                note("Draws a live bar under the player's dialog while this wait runs — '3 / 5' as they get "
                        + "there. Works with the counting conditions (break blocks, kill entities, deal damage, "
                        + "cast spells, buy items...); other conditions show nothing. With several counting "
                        + "conditions the bar follows the first unfinished one, moving on as each completes.");
            }
            case GroupNode gr -> {
                text("title", gr.title(), s -> applyNode(x -> new GroupNode(x.common(), s, ((GroupNode) x).graph())));
                note(gr.graph().nodes().size() + " nodes inside. The group's ports are its Input / Output pins, top to bottom; add or move pins inside to change the ports.");
                button("Open group", () -> view.openGroup(gr.id()));
                button("Ungroup (inline nodes here)", () -> { List<String> ids = model.ungroup(gr.id()); view.selectIds(ids); });
            }
            case net.ledok.npcsld.dialog.node.InputPinNode p -> {
                pinKind(p.kind(), k -> applyNode(x -> ((net.ledok.npcsld.dialog.node.InputPinNode) x).withKind(k)));
                note("Input pin: the port named '" + p.id() + "' on the group node (rename the id to rename it). "
                        + "Flow pins carry the conversation in; value pins carry a boolean from an outer condition / gate into gates inside.");
            }
            case net.ledok.npcsld.dialog.node.OutputPinNode p -> {
                pinKind(p.kind(), k -> applyNode(x -> ((net.ledok.npcsld.dialog.node.OutputPinNode) x).withKind(k)));
                note("Output pin: the port named '" + p.id() + "' on the group node (rename the id to rename it). "
                        + "Flow pins let the conversation leave; value pins expose an inner condition / gate value to the outside.");
            }
            case net.ledok.npcsld.dialog.node.QuestNode q -> QuestForms.build(q, questFields(), nodeId, this::applyNode, () -> model.graph().node(nodeId),
                    (label, current, set) -> component(label, current, set), (from, to) -> { model.editRoot(net.ledok.npcsld.quest.QuestTemplates.withQuest(model.root(), from, to)); rebuildContent(); });
            default -> {}
        }
    }

    /** Rows of the quest forms, in this panel; keystrokes of one field are one undo step here too. */
    private QuestFields questFields() {
        Runnable rebuild = () -> { // where the author was, not back at the top
            float y = scroll.scrollY();
            rebuildContent();
            scroll.scrollTo(y);
        };
        return new QuestFields(stack, inner(), this::canvas, rebuild, (key, change) -> {
            typingKey = key;
            try { change.run(); } finally { typingKey = null; }
        });
    }

    private void pinKind(net.ledok.npcsld.dialog.PortDef.Kind current, Consumer<net.ledok.npcsld.dialog.PortDef.Kind> onChange) {
        dropdown("kind", List.of(net.ledok.npcsld.dialog.PortDef.Kind.FLOW, net.ledok.npcsld.dialog.PortDef.Kind.BOOL), current,
                k -> k == net.ledok.npcsld.dialog.PortDef.Kind.FLOW ? "flow (conversation)" : "value (boolean)",
                k -> { onChange.accept(k); rebuildContent(); });
    }

    /** Nodes the Entry box can start at: its targets, following condition / gate branches. */
    private java.util.Set<String> entryCandidates() {
        DialogGraph g = model.graph();
        java.util.Set<String> out = new java.util.LinkedHashSet<>(), seen = new java.util.HashSet<>();
        java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
        for (EntryEdge e : g.entries()) queue.add(e.target());
        while (!queue.isEmpty()) {
            String id = queue.poll();
            GraphNode n = g.node(id);
            if (n == null || !seen.add(id)) continue;
            if (n instanceof ConditionNode || n instanceof GateNode) {
                for (String port : List.of(net.ledok.npcsld.dialog.PortDef.TRUE, net.ledok.npcsld.dialog.PortDef.FALSE))
                    for (var e : g.outgoing(id, port)) queue.add(e.toNode());
            } else out.add(id);
        }
        return out;
    }

    // ---------------------------------------------------------------- conditions / actions

    private void optionalCondition(String label, Optional<Condition> current, Consumer<Optional<Condition>> onChange) {
        if (current.isEmpty()) {
            label(label);
            button("+ add condition", () -> { onChange.accept(Optional.of(Forms.defaultCondition(ConditionTypes.FLAG))); rebuildContent(); });
            return;
        }
        conditionEditor(label, current.get(), c -> onChange.accept(Optional.of(c)));
        button("remove condition", () -> { onChange.accept(Optional.empty()); rebuildContent(); });
    }

    private void conditionEditor(String label, Condition current, Consumer<Condition> onChange) {
        // Two-level pick: the mod the condition comes from, then the condition. With only Vanilla loaded
        // the first dropdown is skipped, so the editor looks as it always did until a compat mod shows up.
        List<String> groups = Forms.conditionGroups();
        String group = Forms.conditionGroup(current.type());
        if (groups.size() > 1) {
            dropdown(label + " — from", groups, group, g -> g, g -> {
                List<ConditionType<?>> in = Forms.conditionTypes(g);
                if (!in.isEmpty()) { onChange.accept(Forms.defaultCondition(in.get(0))); rebuildContent(); }
            });
        }
        List<ConditionType<?>> types = new ArrayList<>(Forms.conditionTypes(group));
        if (!types.contains(current.type())) types.add(current.type());
        dropdown(label, types, current.type(), Forms::conditionLabel,
                t -> { onChange.accept(Forms.defaultCondition(t)); rebuildContent(); }).searchable(true);
        Forms.Entry<? extends Condition> entry = Forms.CONDITIONS.get(current.type());
        if (entry != null && entry.form().isPresent()) {
            @SuppressWarnings("unchecked") Forms.Form<Condition> form = (Forms.Form<Condition>) (Forms.Form<?>) entry.form().get();
            fields(form, current, onChange);
        } else {
            text("raw JSON", Forms.toJson(Condition.CODEC, current), s -> Forms.fromJson(Condition.CODEC, s).ifPresent(onChange));
        }
    }

    // ---------------------------------------------------------------- action list (in the panel)

    private EntryListWidget<ActionNode.Entry> actionList;

    private List<ActionNode.Entry> currentEntries() {
        return model.graph().node(nodeId) instanceof ActionNode an ? an.entries() : List.of();
    }

    private void applyEntries(List<ActionNode.Entry> list, Object coalesceKey) {
        GraphNode n = model.graph().node(nodeId);
        if (!(n instanceof ActionNode)) return;
        applying = true;
        try { model.edit(model.graph().withNode(new ActionNode(n.common(), list)), coalesceKey); }
        finally { applying = false; }
        // The list's height changes with its entries; re-flow so "+ add action" moves out of the way.
        if (actionList != null) { actionList.refresh(); stack.layout(); }
    }

    /** Each action edits in its own popup; the list stays in the panel. */
    private void openActionEditor(int index) {
        VectorCanvas c = canvas();
        if (c == null || nodeId == null) return;
        ActionEditor.open(c, nodeId, index, this::currentEntries, this::applyEntries, this::rebuildContent);
    }

    private void addActionMenu(Button owner) {
        VectorCanvas c = canvas();
        if (c == null) return;
        float[] at = owner.localToRoot(0, owner.bounds().height());
        List<String> groups = Forms.actionGroups();
        if (groups.size() <= 1) {
            actionTypeMenu(Forms.actionTypes()).open(c, at[0], at[1], owner);
            return;
        }
        // One level per mod: pick the group, then the action from it.
        var menu = net.ledok.vectorlib.client.canvas.widget.ContextMenu.create().width(140);
        for (String group : groups) {
            menu.item(group + " ▸", () -> actionTypeMenu(Forms.actionTypes(group)).open(c, at[0], at[1], owner));
        }
        menu.open(c, at[0], at[1], owner);
    }

    private net.ledok.vectorlib.client.canvas.widget.ContextMenu actionTypeMenu(List<ActionType<?>> types) {
        var menu = net.ledok.vectorlib.client.canvas.widget.ContextMenu.create().width(160);
        for (ActionType<?> type : types) {
            menu.item(Forms.actionLabel(type), () -> {
                List<ActionNode.Entry> next = new ArrayList<>(currentEntries());
                next.add(ActionNode.Entry.of(Forms.defaultAction(type)));
                applyEntries(next, null);
                if (actionList != null) actionList.refresh();
                openActionEditor(next.size() - 1);
            });
        }
        return menu;
    }

    // ---------------------------------------------------------------- wait-for condition list (in the panel)

    private EntryListWidget<Condition> conditionList;

    private List<Condition> waitConditions() {
        return model.graph().node(nodeId) instanceof net.ledok.npcsld.dialog.node.WaitForNode wf
                ? wf.conditions() : List.of();
    }

    private void applyWaitConditions(List<Condition> list, Object coalesceKey) {
        GraphNode n = model.graph().node(nodeId);
        if (!(n instanceof net.ledok.npcsld.dialog.node.WaitForNode wf)) return;
        boolean hadMode = wf.conditions().size() > 1;
        applying = true;
        try { model.edit(model.graph().withNode(wf.withConditions(list)), coalesceKey); }
        finally { applying = false; }
        // Crossing the 1↔2 boundary shows or hides the all/any dropdown: re-flow the whole panel.
        if ((list.size() > 1) != hadMode) { rebuildContent(); return; }
        if (conditionList != null) { conditionList.refresh(); stack.layout(); }
    }

    /** Each condition edits in its own popup; the list stays in the panel. */
    private void openConditionEditor(int index) {
        VectorCanvas c = canvas();
        if (c == null || nodeId == null) return;
        ConditionEditor.open(c, nodeId, index, this::waitConditions, this::applyWaitConditions, this::rebuildContent);
    }

    private void addConditionMenu(Button owner) {
        VectorCanvas c = canvas();
        if (c == null) return;
        float[] at = owner.localToRoot(0, owner.bounds().height());
        List<String> groups = Forms.conditionGroups();
        if (groups.size() <= 1) {
            conditionTypeMenu(Forms.conditionTypes()).open(c, at[0], at[1], owner);
            return;
        }
        // One level per mod: pick the group, then the condition from it.
        var menu = net.ledok.vectorlib.client.canvas.widget.ContextMenu.create().width(140);
        for (String group : groups) {
            menu.item(group + " ▸", () -> conditionTypeMenu(Forms.conditionTypes(group)).open(c, at[0], at[1], owner));
        }
        menu.open(c, at[0], at[1], owner);
    }

    private net.ledok.vectorlib.client.canvas.widget.ContextMenu conditionTypeMenu(List<ConditionType<?>> types) {
        var menu = net.ledok.vectorlib.client.canvas.widget.ContextMenu.create().width(160);
        for (ConditionType<?> type : types) {
            menu.item(Forms.conditionLabel(type), () -> {
                List<Condition> next = new ArrayList<>(waitConditions());
                next.add(Forms.defaultCondition(type));
                applyWaitConditions(next, null);
                openConditionEditor(next.size() - 1);
            });
        }
        return menu;
    }

    /** Render a form's fields for a value; each edit produces a new value via the field setter. */
    private <T> void fields(Forms.Form<T> form, T value, Consumer<T> onChange) {
        // The value evolves as fields change; keep the latest so successive edits compose.
        Object[] current = { value };
        for (Forms.Field<T> f : form.fields()) {
            @SuppressWarnings("unchecked") Function<Void, T> cur = v -> (T) current[0];
            Consumer<String> set = s -> { T nv = f.set().apply(cur.apply(null), s); current[0] = nv; onChange.accept(nv); };
            switch (f.kind()) {
                case ENUM -> dropdown(f.label(), SuggestionPicker.resolve(f.options()), f.get().apply(value), s -> s, set);
                case BOOL -> toggle(f.label(), Boolean.parseBoolean(f.get().apply(value)), b -> set.accept(String.valueOf(b)));
                case INT, FLOAT -> number(f.label(), f.get().apply(value), set);
                case ITEM -> {
                    boolean taggable = value instanceof Condition c2 && Forms.supportsTags(c2.type())
                            || value instanceof Action a2 && Forms.supportsTags(a2.type());
                    itemField(f.label(), f.get().apply(value), set, stackApplier(current, onChange), taggable);
                }
                case JSON -> jsonField(f.label(), f.get().apply(value), set, s -> Forms.readable(f, cur.apply(null), s));
                case TARGET -> questFields().target(f.label(), Forms.fromJson(net.ledok.npcsld.quest.QuestTarget.CODEC, f.get().apply(value)),
                        f.options().contains("optional"),
                        t -> set.accept(t.map(x -> Forms.toJson(net.ledok.npcsld.quest.QuestTarget.CODEC, x)).orElse("")));
                case LIST -> listField(f.label(), f.get().apply(value), f.options(), set);
                case RESOURCE -> {
                    if (f.options().isEmpty()) text(f.label(), f.get().apply(value), set);
                    else resourceField(f.label(), f.get().apply(value), f.options(), set);
                }
                case COMPONENT -> markdownComponentField(f.label(), f.get().apply(value), set);
                default -> text(f.label(), f.get().apply(value), set);
            }
        }
    }

    /** How a stack picked from the inventory applies to the edited value (null = ids only). */
    private <T> java.util.function.Consumer<net.minecraft.world.item.ItemStack> stackApplier(Object[] current, Consumer<T> onChange) {
        Object typeKey = current[0] instanceof Condition c ? c.type() : current[0] instanceof Action a ? a.type() : null;
        Forms.StackApply fn = typeKey == null ? null : Forms.stackApply(typeKey);
        if (fn == null) return null;
        return s -> {
            @SuppressWarnings("unchecked") T nv = (T) fn.apply(current[0], s);
            current[0] = nv;
            onChange.accept(nv);
            rebuildContent(); // the data field's text changed too
        };
    }

    /** An item id field with a picker screen (inventory grid + EMI side panels + search; tags when allowed). */
    private void itemField(String label, String value, Consumer<String> set,
                           @org.jetbrains.annotations.Nullable java.util.function.Consumer<net.minecraft.world.item.ItemStack> onStack,
                           boolean taggable) {
        label(label);
        Stack row = Stack.horizontal().spacing(2);
        TextField f = new TextField(inner() - 38, value, set);
        f.size(inner() - 38, 16);
        row.item(f);
        Button pick = Button.of(36, "pick", null);
        pick.onClick(() -> {
            var mc = net.minecraft.client.Minecraft.getInstance();
            java.util.function.Consumer<net.minecraft.tags.TagKey<net.minecraft.world.item.Item>> onTag = taggable
                    ? t -> { String v = "#" + t.location(); f.text(v); set.accept(v); } : null;
            mc.setScreen(new ItemPickScreen(mc.screen,
                    id -> { f.text(id.toString()); set.accept(id.toString()); }, onStack, onTag));
        });
        pick.size(36, 16);
        row.item(pick);
        stack.item(row);
    }

    /** A resource id field with a "…" button opening the searchable suggestion picker. */
    private void resourceField(String label, String value, List<String> options, Consumer<String> set) {
        label(label);
        Stack row = Stack.horizontal().spacing(2);
        TextField f = new TextField(inner() - 18, value, set);
        f.size(inner() - 18, 16);
        row.item(f);
        Button pick = Button.of(16, "…", null);
        pick.onClick(() -> {
            VectorCanvas c = canvas();
            if (c != null) SuggestionPicker.open(c, label, options, s -> { f.text(s); set.accept(s); });
        });
        pick.size(16, 16);
        row.item(pick);
        stack.item(row);
    }

    /** A multi-select of ids: a summary line and a button opening the checkbox picker. */
    private void listField(String label, String value, List<String> options, Consumer<String> set) {
        label(label);
        List<String> items = SuggestionPicker.splitList(value);
        StringBuilder summary = new StringBuilder();
        for (int i = 0; i < Math.min(3, items.size()); i++) {
            String name = SuggestionPicker.label(options, items.get(i));
            summary.append(i > 0 ? ", " : "").append(name != null ? name : items.get(i));
        }
        if (items.size() > 3) summary.append(" +").append(items.size() - 3);
        Button pick = Button.of(inner(), items.isEmpty() ? "(none) — pick…" : items.size() + " selected: " + summary + " …", null);
        pick.align(TextNode.Align.LEFT);
        pick.onClick(() -> {
            VectorCanvas c = canvas();
            if (c != null) SuggestionPicker.openMulti(c, label, options, items, chosen -> {
                set.accept(SuggestionPicker.joinList(chosen));
                rebuildContent();
            });
        });
        pick.size(inner(), 16);
        stack.item(pick);
    }

    /** A Markdown text field plus ✎ opening the rich text editor (the value round-trips as Markdown). */
    /** A {@code COMPONENT} form field: its value is the component's JSON, edited as Markdown when Markdown can express it. */
    private void markdownComponentField(String label, String json, Consumer<String> set) {
        Optional<String> markdown = Forms.fromJson(ComponentSerialization.CODEC, json).flatMap(MarkdownText::serialize);
        if (markdown.isEmpty()) {
            text(label + " (JSON text component)", json, set);
            return;
        }
        Consumer<String> setMarkdown = s -> set.accept(Forms.toJson(ComponentSerialization.CODEC, MarkdownText.parse(s)));
        label(label);
        Stack row = Stack.horizontal().spacing(2);
        TextField f = new TextField(inner() - 18, markdown.get(), setMarkdown);
        f.size(inner() - 18, 16);
        row.item(f);
        Button edit = Button.of(16, "✎", null);
        edit.onClick(() -> {
            VectorCanvas c = canvas();
            // Component form fields are message action texts (the only kind there is).
            if (c != null) TextEditor.open(c, "Edit " + label, MarkdownText.parse(f.text()),
                    net.ledok.npcsld.util.PlaceholderCatalog.Scope.MESSAGE, comp -> {
                String s = MarkdownText.serialize(comp).orElseGet(() -> MarkdownText.escape(comp.getString()));
                f.text(s);
                setMarkdown.accept(s);
            });
        });
        edit.size(16, 16);
        row.item(edit);
        stack.item(row);
    }

    /** A JSON-ish value: the inline field plus ✎ opening a big multi-line editor. */
    private void jsonField(String label, String value, Consumer<String> set, java.util.function.Predicate<String> readable) {
        TextNode name = FormFields.label(stack, label);
        Consumer<String> put = s -> { set.accept(s); name.color(readable.test(s) ? FormFields.LABEL : FormFields.WRONG); };
        Stack row = Stack.horizontal().spacing(2);
        TextField f = new TextField(inner() - 18, value, put);
        f.size(inner() - 18, 16);
        row.item(f);
        Button edit = Button.of(16, "✎", null);
        edit.onClick(() -> {
            VectorCanvas c = canvas();
            if (c != null) JsonTextEditor.open(c, label, f.text(), s -> { f.text(s); put.accept(s); });
        });
        edit.size(16, 16);
        row.item(edit);
        stack.item(row);
    }

    // ---------------------------------------------------------------- entries & graph

    private void buildEntries() {
        title("Entry");
        note("Wire 'start' to every node that may begin the conversation. Route through Condition / Gate nodes for conditional starts; when several candidates pass, the Dialog with the highest priority wins.");
        List<EntryEdge> list = model.graph().entries();
        if (list.isEmpty()) note("§c(not wired to anything)");
        for (EntryEdge e : list) {
            Stack row = Stack.horizontal().spacing(2);
            row.item(Button.of(inner() - 40, e.target(), () -> view.selectIds(List.of(e.target()))).align(TextNode.Align.LEFT).size(inner() - 40, 14));
            row.item(Button.of(38, "unwire", () -> { apply(g -> g.withoutEntry(e.target())); rebuildContent(); }).size(38, 14));
            stack.item(row);
        }
    }

}
