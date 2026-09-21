package net.ledok.npcsld.client.dialog;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.NpcsLd;
import net.ledok.vectorlib.client.canvas.Anchor;
import net.ledok.vectorlib.client.canvas.NineSlicePanel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * A dialog theme, loaded from resource packs at {@code assets/<ns>/npc_styles/<id>.json}. Every field has a
 * default, so a theme can be as small as {@code {"panel": {"texture": "..."}}}.
 * <p>
 * Colors are {@code "#AARRGGBB"} / {@code "#RRGGBB"} strings or ints.
 */
public record DialogStyle(
        NineSlice panel,
        float width,
        float padding,
        float minHeight,
        Name name,
        Body body,
        Options options,
        Animation animation,
        List<Decoration> decorations,
        Placement placement,
        boolean dimBackground,
        Bubble bubble,
        Progress progress
) {
    // ---------------------------------------------------------------- helpers

    public static final Codec<Integer> COLOR = Codec.either(Codec.INT, Codec.STRING).comapFlatMap(
            e -> e.map(DataResult::success, s -> {
                try {
                    String h = s.startsWith("#") ? s.substring(1) : s;
                    long v = Long.parseLong(h, 16);
                    if (h.length() <= 6) v |= 0xFF000000L;
                    return DataResult.success((int) v);
                } catch (NumberFormatException ex) {
                    return DataResult.error(() -> "Bad color: " + s);
                }
            }),
            i -> com.mojang.datafixers.util.Either.right(String.format(Locale.ROOT, "#%08X", i)));

    public static final Codec<Anchor> ANCHOR = Codec.STRING.comapFlatMap(s -> {
        try { return DataResult.success(Anchor.valueOf(s.toUpperCase(Locale.ROOT))); }
        catch (IllegalArgumentException e) { return DataResult.error(() -> "Bad anchor: " + s); }
    }, a -> a.name().toLowerCase(Locale.ROOT));

    private static final Codec<NineSlicePanel.Mode> MODE = Codec.STRING.comapFlatMap(s -> {
        try { return DataResult.success(NineSlicePanel.Mode.valueOf(s.toUpperCase(Locale.ROOT))); }
        catch (IllegalArgumentException e) { return DataResult.error(() -> "Bad mode: " + s); }
    }, m -> m.name().toLowerCase(Locale.ROOT));

    private static final Codec<List<Float>> VEC2 = Codec.FLOAT.listOf(2, 2);
    private static final Codec<Vec3> VEC3 = Codec.DOUBLE.listOf(3, 3).xmap(l -> new Vec3(l.get(0), l.get(1), l.get(2)), v -> List.of(v.x, v.y, v.z));

    // ---------------------------------------------------------------- parts

    /** Nine-slice texture spec. {@code insets} is [left, top, right, bottom] in texture pixels, or a single number. */
    public record NineSlice(ResourceLocation texture, int textureW, int textureH, List<Float> insets, float borderScale,
                            NineSlicePanel.Mode edgeMode, NineSlicePanel.Mode centerMode, int tint) {
        private static final Codec<List<Float>> INSETS = Codec.either(Codec.FLOAT, Codec.FLOAT.listOf(4, 4))
                .xmap(e -> e.map(f -> List.of(f, f, f, f), l -> l), l -> com.mojang.datafixers.util.Either.right(l));

        public static final Codec<NineSlice> CODEC = RecordCodecBuilder.create(i -> i.group(
                ResourceLocation.CODEC.fieldOf("texture").forGetter(NineSlice::texture),
                Codec.INT.optionalFieldOf("texture_width", 48).forGetter(NineSlice::textureW),
                Codec.INT.optionalFieldOf("texture_height", 48).forGetter(NineSlice::textureH),
                INSETS.optionalFieldOf("insets", List.of(8f, 8f, 8f, 8f)).forGetter(NineSlice::insets),
                Codec.FLOAT.optionalFieldOf("border_scale", 1f).forGetter(NineSlice::borderScale),
                MODE.optionalFieldOf("edge_mode", NineSlicePanel.Mode.STRETCH).forGetter(NineSlice::edgeMode),
                MODE.optionalFieldOf("center_mode", NineSlicePanel.Mode.STRETCH).forGetter(NineSlice::centerMode),
                COLOR.optionalFieldOf("tint", 0xFFFFFFFF).forGetter(NineSlice::tint)
        ).apply(i, NineSlice::new));

        public NineSlicePanel create(float x, float y, float w, float h) {
            return NineSlicePanel.of(texture, textureW, textureH)
                    .insets(insets.get(0), insets.get(1), insets.get(2), insets.get(3))
                    .borderScale(borderScale).edgeMode(edgeMode).centerMode(centerMode).tint(tint)
                    .bounds(x, y, w, h);
        }
    }

    public enum NamePosition {
        INSIDE_TOP, ABOVE, HIDDEN;
        public static final Codec<NamePosition> CODEC = Codecs.lowercaseEnum(NamePosition.class);
    }

    /** Speaker label. {@code background} draws a small nine-slice tab behind it. */
    public record Name(int color, boolean shadow, float scale, NamePosition position, Optional<NineSlice> background,
                       float paddingX, float paddingY) {
        public static final Codec<Name> CODEC = RecordCodecBuilder.create(i -> i.group(
                COLOR.optionalFieldOf("color", 0xFFFFD166).forGetter(Name::color),
                Codec.BOOL.optionalFieldOf("shadow", true).forGetter(Name::shadow),
                Codec.FLOAT.optionalFieldOf("scale", 1f).forGetter(Name::scale),
                NamePosition.CODEC.optionalFieldOf("position", NamePosition.INSIDE_TOP).forGetter(Name::position),
                NineSlice.CODEC.optionalFieldOf("background").forGetter(Name::background),
                Codec.FLOAT.optionalFieldOf("padding_x", 6f).forGetter(Name::paddingX),
                Codec.FLOAT.optionalFieldOf("padding_y", 3f).forGetter(Name::paddingY)
        ).apply(i, Name::new));
        public static final Name DEFAULT = new Name(0xFFFFD166, true, 1f, NamePosition.INSIDE_TOP, Optional.empty(), 6, 3);
    }

    /** Body text incl. typewriter. {@code chars_per_tick <= 0} shows text instantly. */
    public record Body(int color, boolean shadow, float scale, int lineSpacing, float charsPerTick,
                       Optional<ResourceLocation> charSound, float pitchMin, float pitchMax, float volume) {
        public static final Codec<Body> CODEC = RecordCodecBuilder.create(i -> i.group(
                COLOR.optionalFieldOf("color", 0xFFF0F0F0).forGetter(Body::color),
                Codec.BOOL.optionalFieldOf("shadow", false).forGetter(Body::shadow),
                Codec.FLOAT.optionalFieldOf("scale", 1f).forGetter(Body::scale),
                Codec.INT.optionalFieldOf("line_spacing", 1).forGetter(Body::lineSpacing),
                Codec.FLOAT.optionalFieldOf("chars_per_tick", 2f).forGetter(Body::charsPerTick),
                ResourceLocation.CODEC.optionalFieldOf("char_sound").forGetter(Body::charSound),
                Codec.FLOAT.optionalFieldOf("pitch_min", 0.9f).forGetter(Body::pitchMin),
                Codec.FLOAT.optionalFieldOf("pitch_max", 1.1f).forGetter(Body::pitchMax),
                Codec.FLOAT.optionalFieldOf("volume", 0.4f).forGetter(Body::volume)
        ).apply(i, Body::new));
        public static final Body DEFAULT = new Body(0xFFF0F0F0, false, 1f, 1, 2f, Optional.empty(), 0.9f, 1.1f, 0.4f);
    }

    public enum OptionsLayout {
        /** Rows inside the panel, under the text. */
        ATTACHED,
        /** A separate stack of buttons below the panel. */
        FLOATING;
        public static final Codec<OptionsLayout> CODEC = Codecs.lowercaseEnum(OptionsLayout.class);
    }

    public record Options(OptionsLayout layout, Optional<NineSlice> normal, Optional<NineSlice> hover, Optional<NineSlice> disabled,
                          float height, float spacing, float gap, int textColor, int hoverColor, int disabledColor,
                          boolean numberPrefix, float textIndent, boolean textShadow) {
        public static final Codec<Options> CODEC = RecordCodecBuilder.create(i -> i.group(
                OptionsLayout.CODEC.optionalFieldOf("layout", OptionsLayout.ATTACHED).forGetter(Options::layout),
                NineSlice.CODEC.optionalFieldOf("texture").forGetter(Options::normal),
                NineSlice.CODEC.optionalFieldOf("hover_texture").forGetter(Options::hover),
                NineSlice.CODEC.optionalFieldOf("disabled_texture").forGetter(Options::disabled),
                Codec.FLOAT.optionalFieldOf("height", 14f).forGetter(Options::height),
                Codec.FLOAT.optionalFieldOf("spacing", 2f).forGetter(Options::spacing),
                Codec.FLOAT.optionalFieldOf("gap", 6f).forGetter(Options::gap),
                COLOR.optionalFieldOf("text_color", 0xFFFFFFFF).forGetter(Options::textColor),
                COLOR.optionalFieldOf("hover_color", 0xFFFFFFA0).forGetter(Options::hoverColor),
                COLOR.optionalFieldOf("disabled_color", 0xFF808080).forGetter(Options::disabledColor),
                Codec.BOOL.optionalFieldOf("number_prefix", true).forGetter(Options::numberPrefix),
                Codec.FLOAT.optionalFieldOf("text_indent", 6f).forGetter(Options::textIndent),
                Codec.BOOL.optionalFieldOf("text_shadow", true).forGetter(Options::textShadow)
        ).apply(i, Options::new));
        public static final Options DEFAULT = new Options(OptionsLayout.ATTACHED, Optional.empty(), Optional.empty(), Optional.empty(),
                14, 2, 6, 0xFFFFFFFF, 0xFFFFFFA0, 0xFF808080, true, 6, true);
    }

    public enum AnimationKind {
        NONE, GROW, SLIDE_UP, SLIDE_DOWN;
        public static final Codec<AnimationKind> CODEC = Codecs.lowercaseEnum(AnimationKind.class);
    }

    public record Animation(AnimationKind open, AnimationKind close, int durationTicks) {
        public static final Codec<Animation> CODEC = RecordCodecBuilder.create(i -> i.group(
                AnimationKind.CODEC.optionalFieldOf("open", AnimationKind.GROW).forGetter(Animation::open),
                AnimationKind.CODEC.optionalFieldOf("close", AnimationKind.NONE).forGetter(Animation::close),
                Codec.INT.optionalFieldOf("duration_ticks", 5).forGetter(Animation::durationTicks)
        ).apply(i, Animation::new));
        public static final Animation DEFAULT = new Animation(AnimationKind.GROW, AnimationKind.NONE, 5);
    }

    /** A texture pinned to one of the panel's anchor points. */
    public record Decoration(String slot, Anchor anchor, ResourceLocation texture, int textureW, int textureH,
                             float width, float height, float offsetX, float offsetY) {
        public static final Codec<Decoration> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.optionalFieldOf("slot", "decoration").forGetter(Decoration::slot),
                ANCHOR.optionalFieldOf("anchor", Anchor.TOP_CENTER).forGetter(Decoration::anchor),
                ResourceLocation.CODEC.fieldOf("texture").forGetter(Decoration::texture),
                Codec.INT.optionalFieldOf("texture_width", 48).forGetter(Decoration::textureW),
                Codec.INT.optionalFieldOf("texture_height", 12).forGetter(Decoration::textureH),
                Codec.FLOAT.optionalFieldOf("width", 48f).forGetter(Decoration::width),
                Codec.FLOAT.optionalFieldOf("height", 12f).forGetter(Decoration::height),
                Codec.FLOAT.optionalFieldOf("offset_x", 0f).forGetter(Decoration::offsetX),
                Codec.FLOAT.optionalFieldOf("offset_y", 0f).forGetter(Decoration::offsetY)
        ).apply(i, Decoration::new));
    }

    /**
     * Speech bubbles above an NPC's head — ambient lines and conversation asides. Defaults reproduce the
     * built-in look exactly, so a style that says nothing about bubbles still gets the old one.
     * <p>
     * {@code panel} swaps the drawn rounded rectangle for a nine-slice texture; {@code tail_height} of 0
     * removes the little pointer. Whether a bubble shows through walls is a per-bubble choice, not a theme
     * one, so it lives on the node instead.
     */
    public record Bubble(Optional<NineSlice> panel, int fill, int stroke, float strokeWidth, float cornerRadius,
                         float maxWidth, float paddingX, float paddingY, int textColor, float textScale,
                         float tailWidth, float tailHeight, float worldScale, float yOffset, int itemLight) {
        public static final Codec<Bubble> CODEC = RecordCodecBuilder.create(i -> i.group(
                NineSlice.CODEC.optionalFieldOf("panel").forGetter(Bubble::panel),
                COLOR.optionalFieldOf("fill", 0xF2F4F1E8).forGetter(Bubble::fill),
                COLOR.optionalFieldOf("stroke", 0xFF202328).forGetter(Bubble::stroke),
                Codec.FLOAT.optionalFieldOf("stroke_width", 1f).forGetter(Bubble::strokeWidth),
                Codec.FLOAT.optionalFieldOf("corner_radius", 3f).forGetter(Bubble::cornerRadius),
                Codec.FLOAT.optionalFieldOf("max_width", 130f).forGetter(Bubble::maxWidth),
                Codec.FLOAT.optionalFieldOf("padding_x", 6f).forGetter(Bubble::paddingX),
                Codec.FLOAT.optionalFieldOf("padding_y", 5f).forGetter(Bubble::paddingY),
                COLOR.optionalFieldOf("text_color", 0xFF202328).forGetter(Bubble::textColor),
                Codec.FLOAT.optionalFieldOf("text_scale", 1f).forGetter(Bubble::textScale),
                Codec.FLOAT.optionalFieldOf("tail_width", 6f).forGetter(Bubble::tailWidth),
                Codec.FLOAT.optionalFieldOf("tail_height", 4f).forGetter(Bubble::tailHeight),
                Codec.FLOAT.optionalFieldOf("world_scale", 0.02f).forGetter(Bubble::worldScale),
                Codec.FLOAT.optionalFieldOf("y_offset", 0.95f).forGetter(Bubble::yOffset),
                // Light level (0–15) of items drawn in the bubble: lit like their HUD icon at level/15 brightness.
                Codec.intRange(0, 15).optionalFieldOf("item_light", 8).forGetter(Bubble::itemLight)
        ).apply(i, Bubble::new));

        public static final Bubble DEFAULT = new Bubble(Optional.empty(), 0xF2F4F1E8, 0xFF202328, 1, 3,
                130, 6, 5, 0xFF202328, 1, 6, 4, 0.02f, 0.95f, 8);
    }

    /**
     * The wait_for progress row (label, "3 / 5", thin bar) drawn under the panel while a wait with
     * {@code show_progress} runs. Every optional field inherits from the option rows — their texture as the
     * chip behind it, their text color and shadow, their hover color as the bar fill — so a style that says
     * nothing about progress already matches itself; set a field to break away.
     */
    public record Progress(Optional<NineSlice> background, boolean rowBackground, float height,
                           Optional<Integer> labelColor, Optional<Boolean> labelShadow, float labelScale,
                           float barHeight, float barRadius, int trackColor, Optional<Integer> fillColor) {
        public static final Codec<Progress> CODEC = RecordCodecBuilder.create(i -> i.group(
                NineSlice.CODEC.optionalFieldOf("texture").forGetter(Progress::background),
                Codec.BOOL.optionalFieldOf("row_background", true).forGetter(Progress::rowBackground),
                Codec.FLOAT.optionalFieldOf("height", 18f).forGetter(Progress::height),
                COLOR.optionalFieldOf("label_color").forGetter(Progress::labelColor),
                Codec.BOOL.optionalFieldOf("label_shadow").forGetter(Progress::labelShadow),
                Codec.FLOAT.optionalFieldOf("label_scale", 0.75f).forGetter(Progress::labelScale),
                Codec.FLOAT.optionalFieldOf("bar_height", 4f).forGetter(Progress::barHeight),
                Codec.FLOAT.optionalFieldOf("bar_radius", 2f).forGetter(Progress::barRadius),
                COLOR.optionalFieldOf("track_color", 0x50000000).forGetter(Progress::trackColor),
                COLOR.optionalFieldOf("fill_color").forGetter(Progress::fillColor)
        ).apply(i, Progress::new));
        public static final Progress DEFAULT = new Progress(Optional.empty(), true, 18,
                Optional.empty(), Optional.empty(), 0.75f, 4, 2, 0x50000000, Optional.empty());

        /** Chip behind the row: explicit texture, else the option row's, else nothing. */
        public Optional<NineSlice> chip(Options o) {
            return background.isPresent() ? background : rowBackground ? o.normal() : Optional.empty();
        }
        public int labelColor(Options o) { return labelColor.orElse(o.textColor()); }
        public boolean labelShadow(Options o) { return labelShadow.orElse(o.textShadow()); }
        public int fillColor(Options o) { return fillColor.orElse(o.hoverColor()); }
    }

    public enum PlacementMode {
        SCREEN, WORLD_ANCHORED, IN_WORLD,
        /**
         * A HUD overlay at a fixed screen spot that never captures input: the player keeps moving, and
         * clicks/keys go to the game. Lines advance only by auto-continue or server-side waits, so it is
         * for option-less quest steps ("now go open a crafting table…").
         */
        PINNED;
        public static final Codec<PlacementMode> CODEC = Codecs.lowercaseEnum(PlacementMode.class);

        public static Optional<PlacementMode> parse(String s) {
            try { return Optional.of(valueOf(s.toUpperCase(Locale.ROOT))); }
            catch (IllegalArgumentException e) { return Optional.empty(); }
        }
    }

    /**
     * Where the dialog appears. {@code screen}: fixed HUD spot; {@code world_anchored}: follows the NPC on screen;
     * {@code in_world}: billboard above the NPC. Options force the input to be captured regardless of mode.
     */
    public record Placement(PlacementMode mode, Anchor screenAnchor, float offsetX, float offsetY, float scale,
                            Vec3 npcOffset, float worldScale, boolean depthTest, float clampMargin, int itemLight) {
        public static final Codec<Placement> CODEC = RecordCodecBuilder.create(i -> i.group(
                PlacementMode.CODEC.optionalFieldOf("mode", PlacementMode.SCREEN).forGetter(Placement::mode),
                ANCHOR.optionalFieldOf("screen_anchor", Anchor.BOTTOM_CENTER).forGetter(Placement::screenAnchor),
                Codec.FLOAT.optionalFieldOf("offset_x", 0f).forGetter(Placement::offsetX),
                Codec.FLOAT.optionalFieldOf("offset_y", -40f).forGetter(Placement::offsetY),
                Codec.FLOAT.optionalFieldOf("scale", 1f).forGetter(Placement::scale),
                VEC3.optionalFieldOf("npc_offset", new Vec3(0, 2.3, 0)).forGetter(Placement::npcOffset),
                Codec.FLOAT.optionalFieldOf("world_scale", 0.02f).forGetter(Placement::worldScale),
                Codec.BOOL.optionalFieldOf("depth_test", false).forGetter(Placement::depthTest),
                Codec.FLOAT.optionalFieldOf("clamp_margin", 6f).forGetter(Placement::clampMargin),
                // Light level (0–15) of items in an in_world dialog: lit like their HUD icon at level/15 brightness.
                Codec.intRange(0, 15).optionalFieldOf("item_light", 8).forGetter(Placement::itemLight)
        ).apply(i, Placement::new));
        public static final Placement DEFAULT = new Placement(PlacementMode.SCREEN, Anchor.BOTTOM_CENTER, 0, -40, 1,
                new Vec3(0, 2.3, 0), 0.02f, false, 6, 8);

        public Placement withMode(PlacementMode m) {
            return new Placement(m, screenAnchor, offsetX, offsetY, scale, npcOffset, worldScale, depthTest, clampMargin, itemLight);
        }
        public Placement withScreenAnchor(Anchor a) {
            return new Placement(mode, a, offsetX, offsetY, scale, npcOffset, worldScale, depthTest, clampMargin, itemLight);
        }
        public Placement withOffset(float x, float y) {
            return new Placement(mode, screenAnchor, x, y, scale, npcOffset, worldScale, depthTest, clampMargin, itemLight);
        }
        public Placement withScale(float s) {
            return new Placement(mode, screenAnchor, offsetX, offsetY, s, npcOffset, worldScale, depthTest, clampMargin, itemLight);
        }
        public Placement withNpcOffset(Vec3 o) {
            return new Placement(mode, screenAnchor, offsetX, offsetY, scale, o, worldScale, depthTest, clampMargin, itemLight);
        }
        public Placement withWorldScale(float s) {
            return new Placement(mode, screenAnchor, offsetX, offsetY, scale, npcOffset, s, depthTest, clampMargin, itemLight);
        }
        public Placement withItemLight(int light) {
            return new Placement(mode, screenAnchor, offsetX, offsetY, scale, npcOffset, worldScale, depthTest, clampMargin,
                    Math.max(0, Math.min(light, 15)));
        }
    }

    // ---------------------------------------------------------------- root

    public static final Codec<DialogStyle> CODEC = RecordCodecBuilder.create(i -> i.group(
            NineSlice.CODEC.fieldOf("panel").forGetter(DialogStyle::panel),
            Codec.FLOAT.optionalFieldOf("width", 260f).forGetter(DialogStyle::width),
            Codec.FLOAT.optionalFieldOf("padding", 10f).forGetter(DialogStyle::padding),
            Codec.FLOAT.optionalFieldOf("min_height", 40f).forGetter(DialogStyle::minHeight),
            Name.CODEC.optionalFieldOf("name", Name.DEFAULT).forGetter(DialogStyle::name),
            Body.CODEC.optionalFieldOf("text", Body.DEFAULT).forGetter(DialogStyle::body),
            Options.CODEC.optionalFieldOf("options", Options.DEFAULT).forGetter(DialogStyle::options),
            Animation.CODEC.optionalFieldOf("animation", Animation.DEFAULT).forGetter(DialogStyle::animation),
            Decoration.CODEC.listOf().optionalFieldOf("decorations", List.of()).forGetter(DialogStyle::decorations),
            Placement.CODEC.optionalFieldOf("placement", Placement.DEFAULT).forGetter(DialogStyle::placement),
            Codec.BOOL.optionalFieldOf("dim_background", false).forGetter(DialogStyle::dimBackground),
            Bubble.CODEC.optionalFieldOf("bubble", Bubble.DEFAULT).forGetter(DialogStyle::bubble),
            Progress.CODEC.optionalFieldOf("progress", Progress.DEFAULT).forGetter(DialogStyle::progress)
    ).apply(i, DialogStyle::new));

    public static final ResourceLocation DEFAULT_ID = NpcsLd.id("default");

    /** Built-in fallback on vanilla textures, used when a style id is missing. */
    public static final DialogStyle FALLBACK = new DialogStyle(
            new NineSlice(ResourceLocation.withDefaultNamespace("textures/gui/sprites/widget/button.png"), 200, 20,
                    List.of(3f, 3f, 3f, 3f), 1, NineSlicePanel.Mode.STRETCH, NineSlicePanel.Mode.STRETCH, 0xFFFFFFFF),
            260, 8, 40, Name.DEFAULT, Body.DEFAULT, Options.DEFAULT, Animation.DEFAULT, List.of(), Placement.DEFAULT,
            false, Bubble.DEFAULT, Progress.DEFAULT);

    public DialogStyle withPlacement(Placement p) {
        return new DialogStyle(panel, width, padding, minHeight, name, body, options, animation, decorations, p,
                dimBackground, bubble, progress);
    }
    public DialogStyle withWidth(float w) {
        return new DialogStyle(panel, w, padding, minHeight, name, body, options, animation, decorations, placement,
                dimBackground, bubble, progress);
    }
    public DialogStyle withMinHeight(float h) {
        return new DialogStyle(panel, width, padding, h, name, body, options, animation, decorations, placement,
                dimBackground, bubble, progress);
    }
    public DialogStyle withDimBackground(boolean dim) {
        return new DialogStyle(panel, width, padding, minHeight, name, body, options, animation, decorations, placement,
                dim, bubble, progress);
    }
}
