package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.client.dialog.DialogStyles;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.EditorPayloads;
import net.ledok.npcsld.npc.ModelType;
import net.ledok.npcsld.npc.NpcData;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.npcsld.npc.NpcPose;
import net.ledok.npcsld.npc.SkinSource;
import net.ledok.vectorlib.text.MarkdownText;
import net.ledok.vectorlib.client.canvas.Rect;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.Dropdown;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;
import net.ledok.vectorlib.client.canvas.widget.Stack;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.ledok.vectorlib.client.canvas.widget.Toggle;
import net.ledok.vectorlib.client.canvas.widget.Widget;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Full-area NPC editing panel inside the dialog editor: a scrollable column of controls on the left and a
 * live entity preview on the right (drawn by the screen after the canvas). Edits {@link NpcData} and sends
 * the whole record to the server on each change. Part visibility and equipment land here next.
 */
public final class NpcPanel extends Widget {
    private static final float COL = 250;

    private @Nullable NpcEntity npc;
    private NpcData data = NpcData.DEFAULT;
    private final Stack stack = Stack.vertical().spacing(4).padding(8);
    private final ScrollPanel scroll = new ScrollPanel(COL, 100, stack);
    private @Nullable Runnable onChanged;
    private @Nullable Runnable onOpenPose;
    private @Nullable Runnable onOpenEquipment;
    private @Nullable Runnable onOpenStyles;
    private final float[] previewLocal = new float[4]; // x, y, w, h of the preview box, local space

    public NpcPanel() {
        super(240, 200);
    }

    /** Bind to an NPC and rebuild; called each time the panel is toggled on. */
    public void show(NpcEntity npc) {
        this.npc = npc;
        this.data = npc.data();
        refresh();
        rebuildContent();
    }

    /** Called after each applied change (the screen refreshes the head button). */
    public void onChanged(Runnable r) { onChanged = r; }

    /** Called when the pose editor should open (the screen switches to pose mode). */
    public void onOpenPose(Runnable r) { onOpenPose = r; }

    /** Called when the equipment editor should open. */
    public void onOpenEquipment(Runnable r) { onOpenEquipment = r; }

    /** Called when the style editor should open (a separate screen; the panel rebuilds on return). */
    public void onOpenStyles(Runnable r) { onOpenStyles = r; }

    /** Root-space {x1, y1, x2, y2} of the preview box, or null when there is no room for one. */
    public float @Nullable [] previewRect() {
        if (npc == null || previewLocal[2] < 40) return null;
        float[] a = localToRoot(previewLocal[0], previewLocal[1]);
        float[] b = localToRoot(previewLocal[0] + previewLocal[2], previewLocal[1] + previewLocal[3]);
        return new float[] { a[0], a[1], b[0], b[1] };
    }

    @Override
    public Rect bounds() { return new Rect(0, 0, width, height); }

    // Keep content (and text field focus) across hover/focus changes.
    @Override public void onHoverChanged(boolean hovered) { this.hovered = hovered; }
    @Override public void onFocusChanged(boolean focused) { this.focused = focused; }

    @Override
    protected void rebuild() {
        add(Shapes.rect(0, 0, width, height).fill(0xFF232323));
        scroll.size(COL, height);
        add(scroll);
        float pw = (width - COL - 20) / 2, ph = (height - 20) / 2;
        float px = width - pw - 10; // top-right corner
        previewLocal[0] = px; previewLocal[1] = 10; previewLocal[2] = pw; previewLocal[3] = ph;
        if (pw >= 40) {
            add(Shapes.roundRect(px, 10, pw, ph, 4).fill(0xFF1B1D22).stroke(Stroke.of(0xFF3A4048, 1)));
            add(TextNode.of("§8move the mouse to turn").at(px + pw / 2, 10 + ph - 12)
                    .align(TextNode.Align.CENTER).scale(0.75f).pickable(false));
        }
    }

    // ---------------------------------------------------------------- content

    private float inner() { return COL - 16 - 8; }

    private void label(String text) { stack.item(TextNode.of(text).color(0xFFB0B0B0).scale(0.8f)); }
    private void note(String text) { stack.item(TextNode.of(text).color(0xFF707070).scale(0.75f).maxWidth((int) inner())); }

    private <T> Dropdown<T> dropdown(String label, List<T> options, T selected, Function<T, String> labeler, Consumer<T> onSelect) {
        label(label);
        Dropdown<T> d = new Dropdown<>(inner(), options, selected, t -> Component.literal(labeler.apply(t)), onSelect);
        d.size(inner(), 16);
        stack.item(d);
        return d;
    }

    private TextField field(String value, Runnable onSubmitApply, TextField[] out) {
        TextField f = new TextField(inner(), value, null);
        f.size(inner(), 16);
        out[0] = f;
        f.onSubmit(onSubmitApply);
        stack.item(f);
        return f;
    }

    private void rebuildContent() {
        stack.clear();
        if (npc == null) { stack.layout(); return; }

        stack.item(TextNode.of("NPC — " + data.name().getString()).color(0xFF7DF9FF).shadow(true));

        Optional<String> nameMarkdown = MarkdownText.serialize(data.name());
        if (nameMarkdown.isPresent()) {
            label("name (Markdown · sizes don't apply to names · Enter applies)");
            Stack nameRow = Stack.horizontal().spacing(2);
            TextField name = new TextField(inner() - 18, nameMarkdown.get(), null);
            name.size(inner() - 18, 16);
            name.onSubmit(() -> apply(d -> d.withName(MarkdownText.parse(name.text()))));
            nameRow.item(name);
            nameRow.item(Button.of(16, "✎", () -> {
                VectorCanvas c = canvas();
                if (c != null) TextEditor.open(c, "Edit name", data.name(), comp -> apply(d -> d.withName(comp)));
            }).size(16, 16));
            stack.item(nameRow);
        } else {
            // Markdown can't express it (a translation, click events…): edit the JSON component.
            label("name (JSON text component · Enter applies)");
            TextField name = new TextField(inner(), Forms.toJson(net.minecraft.network.chat.ComponentSerialization.CODEC, data.name()), null);
            name.size(inner(), 16);
            name.onSubmit(() -> Forms.fromJson(net.minecraft.network.chat.ComponentSerialization.CODEC, name.text())
                    .ifPresent(comp -> apply(d -> d.withName(comp))));
            stack.item(name);
        }

        stack.gap(4);

        // ---- model: the player model (with skins) or any living mob rendered in the NPC's place
        List<String> models = new ArrayList<>();
        models.add("(player)");
        for (var type : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE) {
            if (type == net.ledok.npcsld.npc.NpcsLdEntities.npc()) continue;
            @SuppressWarnings("unchecked") var livingType =
                    (net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.LivingEntity>)
                            (net.minecraft.world.entity.EntityType<?>) type;
            try {
                if (!net.minecraft.world.entity.ai.attributes.DefaultAttributes.hasSupplier(livingType)) continue;
            } catch (Exception e) {
                continue;
            }
            models.add(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(type).toString());
        }
        models.subList(1, models.size()).sort(String::compareTo);
        dropdown("model", models, data.mobModel().map(Object::toString).orElse("(player)"), s -> s,
                s -> apply(d -> d.withMobModel(s.startsWith("(") ? Optional.empty()
                        : Optional.ofNullable(ResourceLocation.tryParse(s)))))
                .searchable(true);

        if (data.mobModel().isEmpty()) {
            // ---- skin (player model only)
            dropdown("skin", List.of(SkinSource.Type.values()), data.skin().type(),
                    t -> switch (t) { case DEFAULT -> "bundled skin"; case PLAYER -> "player's skin"; case URL -> "from a URL (png)"; },
                    this::switchSkinType);
            switch (data.skin()) {
                case SkinSource.Default def -> {
                    List<String> names = new ArrayList<>(net.ledok.npcsld.client.npc.NpcSkins.DEFAULT_NAMES);
                    names.sort(String::compareTo);
                    dropdown("which one", names, def.name(), n -> n, n -> apply(d -> d.withSkin(new SkinSource.Default(n))));
                    label("or a texture of a mod / pack, my_pack:npc/baker (Enter applies)");
                    TextField[] f = new TextField[1];
                    field(def.name().indexOf(':') >= 0 ? def.name() : "", () -> {
                        String own = f[0].text().trim();
                        apply(d -> d.withSkin(own.isEmpty() ? SkinSource.Default.STEVE : new SkinSource.Default(own)));
                    }, f);
                }
                case SkinSource.Player p -> {
                    label("player name (Enter applies)");
                    TextField[] f = new TextField[1];
                    field(p.name(), () -> apply(d -> d.withSkin(new SkinSource.Player(f[0].text().trim()))), f);
                }
                case SkinSource.Url u -> {
                    label("skin png url (Enter applies)");
                    TextField[] f = new TextField[1];
                    field(u.url(), () -> apply(d -> d.withSkin(new SkinSource.Url(f[0].text().trim()))), f);
                }
            }
        } else {
            note("Rendering as " + data.mobModel().get() + ". Skin and pose apply to the player model only.");
        }
        stack.gap(4);

        // ---- pose (all pose choices live in the pose editor)
        label("pose: " + data.pose().kind().name().toLowerCase(java.util.Locale.ROOT)
                + (data.pose().hidden().isEmpty() ? "" : " · " + data.pose().hidden().size() + " part(s) hidden"));
        label("special");
        Stack special1 = Stack.horizontal().spacing(6);
        special1.item(Toggle.of(inner() / 2 - 3, "name visible", data.nameVisible(), v -> apply(d -> d.withNameVisible(v))));
        special1.item(Toggle.of(inner() / 2 - 3, "invulnerable", data.invulnerable(), v -> apply(d -> d.withInvulnerable(v))));
        stack.item(special1);
        Stack special2 = Stack.horizontal().spacing(6);
        special2.item(Toggle.of(inner() / 2 - 3, "no gravity", data.noGravity(), v -> apply(d -> d.withNoGravity(v))));
        special2.item(Toggle.of(inner() / 2 - 3, "silent", data.silent(), v -> apply(d -> d.withSilent(v))));
        stack.item(special2);
        stack.gap(4);

        Button poseBtn = Button.of(inner(), data.mobModel().isEmpty() ? "Pose editor…" : "Pose editor… (player model only)",
                () -> { if (onOpenPose != null) onOpenPose.run(); });
        poseBtn.size(inner(), 16);
        poseBtn.enabled(data.mobModel().isEmpty()); // mob models animate themselves; per-part posing is locked
        stack.item(poseBtn);
        stack.item(Button.of(inner(), "Equipment…", () -> { if (onOpenEquipment != null) onOpenEquipment.run(); })
                .size(inner(), 16));
        Button attrs = Button.of(inner(), "Attributes… (planned)", () -> {});
        attrs.size(inner(), 16);
        attrs.enabled(false);
        stack.item(attrs);
        stack.gap(4);

        // ---- style & dialog
        List<String> styles = new ArrayList<>();
        styles.add("(default)");
        DialogStyles.get().all().keySet().stream().map(ResourceLocation::toString).sorted().forEach(styles::add);
        dropdown("dialog style", styles, data.style().map(ResourceLocation::toString).orElse("(default)"), s -> s,
                s -> apply(d -> d.withStyle(s.startsWith("(") ? Optional.empty() : Optional.ofNullable(ResourceLocation.tryParse(s)))))
                .searchable(true);
        if (data.style().map(s -> s.getNamespace().equals("config")).orElse(false)) {
            stack.item(TextNode.of("⚠ config: styles are client-side — on a server, players without this file see the default. Ship it in a resource pack to share it.")
                    .color(0xFFFFD166).scale(0.75f).maxWidth((int) inner()));
        }
        stack.item(Button.of(inner(), "✎ Style editor… (place & size a copy of a style)",
                () -> { if (onOpenStyles != null) onOpenStyles.run(); }).size(inner(), 16));
        note("dialog: " + data.dialog().map(Object::toString).orElse("(none — a placeholder is used)")
                + " — edit it via the graph button in the toolbar.");
        note("Runs on the NPC itself in a loop: Dialog nodes appear as speech bubbles above it, Wait nodes pace it (20 ticks = 1s). Conditions read false, actions are skipped.");
        stack.gap(4);

        // ---- reputation & who sees it
        stack.item(TextNode.of("Quests and reputation").color(0xFFFFD98A).shadow(true).scale(0.9f));
        QuestFields f = new QuestFields(stack, inner(), this::canvas, this::rebuildKeepingPlace);
        String none = "(none: it has no regard to win or lose)";
        List<String> reputations = new ArrayList<>(List.of(none));
        reputations.addAll(QuestLibrary.reputations().keySet());
        String own = data.reputation().map(ResourceLocation::toString).orElse(none);
        if (!reputations.contains(own)) reputations.add(own);
        f.choice("reputation (NPCs that share one form a group)", reputations, own, s -> s.equals(none) ? s : QuestLibrary.reputationTitle(s),
                s -> applyInPlace(d -> d.withReputation(s.equals(none) ? Optional.empty() : Optional.ofNullable(ResourceLocation.tryParse(s)))));
        f.button("Quests, reputation, settings…", () -> QuestStudioScreen.open(net.minecraft.client.Minecraft.getInstance().screen, "reputation"));
        f.label("there only for players for whom (creative operators always see it)");
        f.conditions("visible when", () -> data.visibleWhen(), (v, key) -> applyInPlace(d -> d.withVisibleWhen(v)));
        stack.gap(4);
        note("Planned: attributes (health, scale, speed) and custom model import (locks the pose editor, custom textures).");
        stack.layout();
        scroll.scrollTo(0);
    }

    private void switchSkinType(SkinSource.Type t) {
        SkinSource next = switch (t) {
            case DEFAULT -> SkinSource.Default.STEVE;
            case PLAYER -> new SkinSource.Player(net.minecraft.client.Minecraft.getInstance().getUser().getName());
            case URL -> new SkinSource.Url("");
        };
        if (next.type() != data.skin().type()) apply(d -> d.withSkin(next));
    }

    private void rebuildKeepingPlace() {
        float y = scroll.scrollY();
        rebuildContent();
        scroll.scrollTo(y);
    }

    /** Apply without rebuilding, for forms that do so by themselves. */
    private void applyInPlace(UnaryOperator<NpcData> change) {
        if (npc == null) return;
        data = change.apply(data);
        send();
        if (onChanged != null) onChanged.run();
    }

    private void apply(UnaryOperator<NpcData> change) {
        if (npc == null) return;
        data = change.apply(data);
        send();
        rebuildContent();
        if (onChanged != null) onChanged.run();
    }

    private void send() {
        String json = NpcData.CODEC.encodeStart(net.ledok.npcsld.dialog.DialogManager.ops(), data).result()
                .map(DialogManager.GSON::toJson).orElse(null);
        if (json != null) DialogNetwork.INSTANCE.sendToServer(new EditorPayloads.UpdateNpc(npc.getId(), json));
    }
}
