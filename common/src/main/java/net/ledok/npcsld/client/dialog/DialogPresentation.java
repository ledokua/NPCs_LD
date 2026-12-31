package net.ledok.npcsld.client.dialog;

import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.vectorlib.client.canvas.Anchor;
import net.ledok.vectorlib.client.canvas.ImageNode;
import net.ledok.vectorlib.client.canvas.NineSlicePanel;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Turns a {@link DialogPayloads.DialogView} + {@link DialogStyle} into a live {@link VectorCanvas}:
 * typewriter text with per-character sound, option rows with hover/disabled states, decorations, and open
 * animation. Shared by the blocking screen and the non-blocking overlay.
 */
public final class DialogPresentation {
    /** An option row's hit box in canvas units. */
    public record Row(float top, float bottom, int optionIndex, boolean enabled) {}

    private final DialogStyle style;
    private final DialogPayloads.DialogView view;
    private final VectorCanvas canvas;
    private final List<Row> rows = new ArrayList<>();
    private final List<NineSlicePanel> rowPanels = new ArrayList<>();
    private final List<TextNode> rowTexts = new ArrayList<>();

    private TextNode bodyNode;
    private final int totalChars;
    private int revealed;
    private final long openedAt;
    /** Game tick the text finished appearing, or -1 while it is still typing. */
    private long revealedAt;
    private int hovered = -1;
    private float lastSoundAt = -10;

    public DialogPresentation(DialogStyle style, DialogPayloads.DialogView view) {
        this.style = style;
        this.view = view;
        this.canvas = VectorCanvas.create(style.width(), style.minHeight());
        String full = view.text().getString();
        // Codepoints, the unit TextNode.visibleCodepoints reveals by.
        this.totalChars = full.codePointCount(0, full.length());
        this.revealed = style.body().charsPerTick() <= 0 ? totalChars : 0;
        this.openedAt = gameTime();
        // Instant styles and empty lines are readable from the first frame, so there is no transition to
        // watch for later — stamp it now or nothing ever would.
        this.revealedAt = revealed >= totalChars ? openedAt : -1;
        build();
    }

    public VectorCanvas canvas() { return canvas; }
    public DialogStyle style() { return style; }
    public DialogPayloads.DialogView view() { return view; }
    public List<Row> rows() { return rows; }
    public boolean fullyRevealed() { return revealed >= totalChars; }

    /** Game tick the text became fully readable, or -1 if it still is not. */
    public long revealedAt() { return revealedAt; }

    public void revealAll() {
        revealed = totalChars;
        bodyNode.visibleCodepoints(-1);
        if (revealedAt < 0) revealedAt = gameTime();
    }

    // ---------------------------------------------------------------- layout

    private void build() {
        Font font = Minecraft.getInstance().font;
        float pad = style.padding();
        float w = style.width();
        float inner = w - 2 * pad;
        DialogStyle.Name nameSpec = style.name();
        DialogStyle.Options opt = style.options();
        boolean hasName = nameSpec.position() != DialogStyle.NamePosition.HIDDEN && !view.speaker().getString().isEmpty();
        boolean attached = opt.layout() == DialogStyle.OptionsLayout.ATTACHED;
        // A pinned line cannot be clicked, so a continue row would be a lie; auto-continue or a wait_for
        // moves it on instead.
        boolean showContinue = view.canContinue() && style.placement().mode() != DialogStyle.PlacementMode.PINNED;
        int rowCount = view.options().size() + (showContinue ? 1 : 0);

        // Vertical layout inside the panel.
        float y = pad;
        float nameH = font.lineHeight * nameSpec.scale();
        if (hasName && nameSpec.position() == DialogStyle.NamePosition.INSIDE_TOP) y += nameH + 4;
        // The whole text is laid out once; the typewriter only raises how much of it is drawn, so lines never
        // jump or re-wrap as it types, and the panel is as tall as the full text from the start.
        bodyNode = TextNode.of(view.text()).maxWidth((int) inner)
                .scale(style.body().scale()).color(style.body().color()).shadow(style.body().shadow())
                .lineSpacing(style.body().lineSpacing()).visibleCodepoints(revealed >= totalChars ? -1 : revealed);
        float bodyH = bodyNode.height(font);
        float bodyTop = y;
        y += bodyH;
        float rowsTop = y + (rowCount > 0 ? opt.gap() : 0);
        List<Component> labels = new ArrayList<>();
        for (DialogPayloads.OptionView o : view.options()) {
            labels.add(opt.numberPrefix() ? Component.literal((labels.size() + 1) + ". ").append(o.text()) : o.text());
        }
        if (showContinue) labels.add(Component.translatable("npcs_ld.dialog.continue"));
        float rw = attached ? inner : w;
        float rowsH = Math.max(0, rowCount - 1) * opt.spacing();
        for (Component label : labels) rowsH += rowHeight(label, rw);
        float panelH = Math.max(style.minHeight(), (attached ? rowsTop + rowsH : y) + pad);

        // Name tab above the panel shifts everything down.
        float top = 0;
        float tabH = hasName && nameSpec.position() == DialogStyle.NamePosition.ABOVE ? nameH + 2 * nameSpec.paddingY() : 0;
        top += tabH;
        float floatingH = !attached && rowCount > 0 ? opt.gap() + rowsH : 0;
        canvas.size(w, top + panelH + floatingH);

        NineSlicePanel panel = canvas.add(style.panel().create(0, top, w, panelH));
        for (DialogStyle.Decoration d : style.decorations()) {
            panel.decorate(d.slot(), d.anchor(), d.offsetX(), d.offsetY(),
                    ImageNode.of(d.texture(), -d.width() / 2, -d.height() / 2, d.width(), d.height(), d.textureW(), d.textureH()));
        }

        if (hasName) {
            TextNode name = TextNode.of(view.speaker()).scale(nameSpec.scale()).color(nameSpec.color()).shadow(nameSpec.shadow());
            if (nameSpec.position() == DialogStyle.NamePosition.INSIDE_TOP) {
                panel.add(name.at(pad, top + pad));
            } else {
                float tw = font.width(view.speaker()) * nameSpec.scale() + 2 * nameSpec.paddingX();
                float tx = pad;
                nameSpec.background().ifPresent(bg -> canvas.add(bg.create(tx, 0, tw, tabH)));
                canvas.add(name.at(tx + nameSpec.paddingX(), nameSpec.paddingY()));
            }
        }
        panel.add(bodyNode.at(pad, top + bodyTop));

        // Option rows.
        if (rowCount == 0) return;
        float ry = attached ? top + rowsTop : top + panelH + opt.gap();
        if (attached) {
            panel.add(Shapes.line(pad, ry - opt.gap() / 2, w - pad, ry - opt.gap() / 2, Stroke.of(0x30FFFFFF, 1)));
        }
        float rx = attached ? pad : 0;
        for (int i = 0; i < labels.size(); i++) {
            boolean option = i < view.options().size();
            addRow(ry, rx, rw, labels.get(i), option ? view.options().get(i).index() : DialogPayloads.Choose.CONTINUE,
                    !option || view.options().get(i).enabled());
            ry += rowHeight(labels.get(i), rw) + opt.spacing();
        }
    }

    /** The label of a row, wrapped when it is wider than the row. */
    private TextNode rowText(Component label, float w) {
        return TextNode.of(label).maxWidth(Math.max(20, (int) (w - 2 * style.options().textIndent())));
    }

    /** The style's height for one line, and room for every further one. */
    private float rowHeight(Component label, float w) {
        Font font = Minecraft.getInstance().font;
        return style.options().height() + Math.max(0, rowText(label, w).height(font) - font.lineHeight);
    }

    private void addRow(float y, float x, float w, Component label, int index, boolean enabled) {
        DialogStyle.Options opt = style.options();
        Optional<DialogStyle.NineSlice> tex = enabled ? opt.normal() : opt.disabled().or(opt::normal);
        float h = rowHeight(label, w);
        NineSlicePanel p = tex.map(t -> t.create(x, y, w, h)).orElse(null);
        if (p != null) canvas.add(p);
        rowPanels.add(p);
        float th = Minecraft.getInstance().font.lineHeight;
        TextNode t = canvas.add(rowText(label, w).at(x + opt.textIndent(), y + (opt.height() - th) / 2 + 1)
                .color(enabled ? opt.textColor() : opt.disabledColor()).shadow(opt.textShadow() && enabled));
        rowTexts.add(t);
        rows.add(new Row(y, y + h, index, enabled));
    }

    // ---------------------------------------------------------------- wait_for progress

    private @Nullable net.ledok.vectorlib.client.canvas.CanvasGroup progressGroup;
    private float progressTop;

    /**
     * Show or update the live wait_for progress row ("Zombies slain   3 / 5" over a thin bar) below the
     * panel, styled by the theme's {@code progress} section (which inherits from the option rows by
     * default). The first call grows the canvas; later ones rebuild just this group. A new line builds a
     * new presentation, so the row disappears with the wait that owned it.
     */
    public void progress(Component label, int current, int target) {
        if (target <= 0) return;
        DialogStyle.Options opt = style.options();
        DialogStyle.Progress pr = style.progress();
        if (progressGroup == null) {
            progressTop = canvas.height() + opt.gap();
            progressGroup = canvas.add(new net.ledok.vectorlib.client.canvas.CanvasGroup());
            canvas.size(canvas.width(), progressTop + pr.height());
        }
        progressGroup.clear();
        float pad = style.padding();
        float w = canvas.width();
        float y = progressTop;
        pr.chip(opt).ifPresent(t -> progressGroup.add(t.create(0, y, w, pr.height())));
        float inner = w - 2 * pad;
        Font font = Minecraft.getInstance().font;
        int textColor = pr.labelColor(opt);
        boolean textShadow = pr.labelShadow(opt);
        float textY = y + 3;
        if (!label.getString().isEmpty()) {
            progressGroup.add(TextNode.of(label).at(pad, textY)
                    .scale(pr.labelScale()).color(textColor).shadow(textShadow));
        }
        Component nums = Component.literal(current + " / " + target);
        progressGroup.add(TextNode.of(nums).at(w - pad - font.width(nums) * pr.labelScale(), textY)
                .scale(pr.labelScale()).color(textColor).shadow(textShadow));
        float barY = y + pr.height() - pr.barHeight() - 3;
        progressGroup.add(Shapes.roundRect(pad, barY, inner, pr.barHeight(), pr.barRadius()).fill(pr.trackColor()));
        float frac = Mth.clamp(current / (float) target, 0, 1);
        if (frac > 0) {
            progressGroup.add(Shapes.roundRect(pad, barY, Math.max(pr.barHeight(), inner * frac), pr.barHeight(), pr.barRadius())
                    .fill(pr.fillColor(opt) | 0xFF000000));
        }
    }

    // ---------------------------------------------------------------- per-frame

    /** Advance typewriter + animation. Call every frame before rendering. */
    public void tick(float partialTick) {
        long now = gameTime();
        float elapsed = (now - openedAt) + partialTick;

        // Typewriter
        if (revealed < totalChars) {
            int target = Math.min(totalChars, (int) (elapsed * style.body().charsPerTick()));
            if (target > revealed) {
                revealed = target;
                if (revealed >= totalChars) revealedAt = now;
                bodyNode.visibleCodepoints(revealed >= totalChars ? -1 : revealed);
                if (style.body().charSound().isPresent() && elapsed - lastSoundAt >= 2) {
                    lastSoundAt = elapsed;
                    float pitch = Mth.lerp((float) Math.random(), style.body().pitchMin(), style.body().pitchMax());
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(
                            SoundEvent.createVariableRangeEvent(style.body().charSound().get()), pitch, style.body().volume()));
                }
            }
        }

        // Open animation on the root transform.
        DialogStyle.Animation anim = style.animation();
        float t = anim.durationTicks() <= 0 ? 1 : Mth.clamp(elapsed / anim.durationTicks(), 0, 1);
        float ease = 1 - (1 - t) * (1 - t);
        canvas.transform.translate(0, 0).scale(1).pivot(canvas.width() / 2, canvas.height());
        switch (anim.open()) {
            case GROW -> canvas.transform.scale(0.6f + 0.4f * ease);
            case SLIDE_UP -> canvas.transform.translate(0, (1 - ease) * 20);
            case SLIDE_DOWN -> canvas.transform.translate(0, -(1 - ease) * 20);
            case NONE -> {}
        }
    }

    /** Highlight the row under the pointer (index into {@link #rows()}, or -1). */
    public void hover(int rowIndex) {
        if (rowIndex == hovered) return;
        hovered = rowIndex;
        DialogStyle.Options opt = style.options();
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            boolean h = i == rowIndex && r.enabled();
            rowTexts.get(i).color(!r.enabled() ? opt.disabledColor() : h ? opt.hoverColor() : opt.textColor());
            NineSlicePanel p = rowPanels.get(i);
            if (p != null && r.enabled()) {
                DialogStyle.NineSlice tex = (h ? opt.hover().or(opt::normal) : opt.normal()).orElse(null);
                if (tex != null) p.texture(tex.texture()).tint(tex.tint());
            }
        }
    }

    /** Row index at a canvas-space point, or -1. */
    public int rowAt(float x, float y) {
        if (x < 0 || x > canvas.width()) return -1;
        for (int i = 0; i < rows.size(); i++) {
            if (y >= rows.get(i).top() && y < rows.get(i).bottom()) return i;
        }
        return -1;
    }

    private static long gameTime() {
        var level = Minecraft.getInstance().level;
        return level != null ? level.getGameTime() : 0;
    }
}
