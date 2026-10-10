package net.ledok.npcsld.client.dialog;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.ledok.npcsld.client.npc.NpcSkins;
import net.ledok.npcsld.npc.ModelType;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.npcsld.npc.SkinSource;
import net.ledok.npcsld.util.HeadPlaceholders;
import net.ledok.npcsld.util.ImagePlaceholders;
import net.ledok.npcsld.util.ItemPlaceholders;
import net.ledok.npcsld.util.NpcHeadPlaceholders;
import net.ledok.npcsld.util.PlaceholderArgs;
import net.ledok.npcsld.util.PlayerHeadPlaceholders;
import net.ledok.vectorlib.text.TextSize;
import net.ledok.vectorlib.client.canvas.CanvasNode;
import net.ledok.vectorlib.client.canvas.CanvasRenderContext;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Item icons and images in dialog text. {@link #apply} swaps each {@code {item:id}}, {@code {item:#tag}} or
 * {@code {image:texture}} that names something for one glyph of the {@code npcs_ld:inline} space font — an invisible
 * char whose advance reserves the room (an image's follows its aspect), so wrapping, measuring and the typewriter
 * (one char) keep working untouched — with the reference carried in the glyph's style insertion. Every VectorLib
 * {@link TextNode} then calls back here to draw at that glyph: in the text's own layer on the HUD (so panels and
 * popups drawn later cover it), and in the world for bubbles. A tag shows its items in turn, once a second, the way
 * recipe viewers show tags; an animated texture plays. {@code {player_head}} is drawn the same way as a square image:
 * the face (and hat layer) of whoever is looking, read from this client's own skin at draw time, so a skin that
 * finishes loading after the text was laid out shows up without anything being redone. {@code {npc_head}} is the
 * talking NPC's face: the NPC is known where the text is displayed ({@link NpcFace}), and its skin setting rides in the
 * glyph, so drawing needs no entity (the history log keeps the face after the NPC unloads) while the texture is
 * still looked up per draw from {@link NpcSkins}' cache, where a player or URL skin appears once loaded.
 * <p>
 * Written with a size or position ({@code |64x64|center}), a placeholder in wrapped text is a <em>block</em>: its
 * glyph gets a line of its own, which the text node makes as tall as the block ({@link #lineHeight}), and the block
 * is drawn across that line — left, centered, right, or stretched to the wrap width ({@code fit}).
 * <p>
 * Items drawn in the world (bubbles, in_world dialogs) are lit like their HUD icon, not by the world, at a fixed
 * brightness: a light level from 0 to 15 written on the placeholder ({@code |light12}) or else the style's.
 * <p>
 * In a sized run (a heading or a {@code {size:}} span, see {@link TextSize}) the glyph keeps the run's size carrier with
 * its own reference after it ({@link TextSize#withPayload}), and everything is drawn in the run's own units: icons,
 * pictures and blocks grow with the text around them, and a {@code fit} block still spans the wrap width.
 * <p>
 * While a screen collects them, HUD item icons remember where they were drawn and by which text node, so hovering
 * one shows the vanilla item tooltip — only where that text is really under the pointer.
 */
public final class InlineIcons {
    private InlineIcons() {}

    public static final ResourceLocation FONT = ResourceLocation.fromNamespaceAndPath("npcs_ld", "inline");
    /** The light level of items in the world when neither the placeholder nor a style says: half brightness. */
    public static final int DEFAULT_ITEM_LIGHT = 8;
    private static final String ITEM_GLYPH = "";
    /** Width glyphs: {@code U+E100 + n} advances n font pixels, for n up to {@link #MAX_IMAGE_ADVANCE} (inline.json). */
    private static final int IMAGE_GLYPH_BASE = 0xE100;
    static final int MAX_IMAGE_ADVANCE = 130;
    /** Room kept on each side of an image, as the item glyph keeps around its icon. */
    private static final int IMAGE_PAD = 1;
    /** An inline item: {@code npcs_ld:item|id or #tag|count|light}. */
    private static final String ITEM_PREFIX = "npcs_ld:item|";
    private static final String IMAGE_PREFIX = "npcs_ld:image|";
    /** An inline {@code {player_head}}: nothing to carry, the skin is the viewer's own. */
    private static final String HEAD_INSERTION = "npcs_ld:head";
    /** An inline {@code {npc_head}}: {@code npcs_ld:npc_head|}{@link #faceToken skin token}. */
    private static final String NPC_HEAD_PREFIX = "npcs_ld:npc_head|";
    /**
     * A block: {@code npcs_ld:block|item|id|count|width|height|position|light}, {@code npcs_ld:block|image|texture|1|
     * width|height|position}, {@code npcs_ld:block|head|-|1|width|height|position} or {@code npcs_ld:block|npc_head|
     * skin token|1|width|height|position}, width and height 0 when unwritten.
     */
    private static final String BLOCK_PREFIX = "npcs_ld:block|";
    /**
     * All placeholders in one pass: kind and id as written, or the head's name for {@code {player_head}} and
     * {@code {npc_head}}, then the arguments — the id and argument rules of their own patterns.
     */
    private static final Pattern INLINE = Pattern.compile(
            "\\{(?:(item|image):([^|{}\\s]+)|(player_head|npc_head))((?:\\|[^|{}]*)*)}");
    /** A block head's edge when no size is written: an item block's, since the face's own 8 pixels are just a line. */
    private static final float HEAD_BLOCK_SIZE = 16;
    /** The face and the hat layer over it in a skin, as UVs: skins are 64×64 once loaded (legacy 64×32 ones are converted). */
    private static final float[] FACE_UV = { 8 / 64f, 8 / 64f, 16 / 64f, 16 / 64f };
    private static final float[] HAT_UV = { 40 / 64f, 8 / 64f, 48 / 64f, 16 / 64f };
    /** Icon edge in font pixels, and an image's height: the height of a text line's glyphs. */
    private static final float SIZE = 8;
    /** A block item's edge when no size is written: a hotbar slot's. */
    private static final float ITEM_BLOCK_SIZE = 16;
    /** Room above and below a block, so it does not touch the lines around it. */
    private static final float BLOCK_PAD = 1;
    /**
     * Depth squash for HUD item models: a block model then spans a fraction of one canvas layer step, so the
     * next primitive the canvas draws lands in front of it.
     */
    private static final float HUD_DEPTH = 0.001f;

    /** Vanilla's item light directions, and the turns its HUD lighting gives them for block and flat item models. */
    private static final Vector3f LIGHT_0 = new Vector3f(0.2f, 1.0f, -0.7f).normalize();
    private static final Vector3f LIGHT_1 = new Vector3f(-0.2f, 1.0f, 0.7f).normalize();
    private static final Matrix4f HUD_3D_LIGHTS = new Matrix4f().scaling(1, -1, 1)
            .rotateYXZ(1.0821041f, 3.2375858f, 0).rotateYXZ(-0.3926991f, 2.3561945f, 0);
    private static final Matrix4f HUD_FLAT_LIGHTS = new Matrix4f().rotationY(-0.3926991f).rotateX(2.3561945f);

    /** Insertion → icon; placeholders are parsed once, not per frame. */
    private static final Map<String, Icon> ICONS = new HashMap<>();
    /** Insertion → texture; empty for a malformed insertion. */
    private static final Map<String, Optional<ResourceLocation>> IMAGES = new HashMap<>();
    private static final Map<String, Block> BLOCKS = new HashMap<>();
    /** Inline {@code {npc_head}} insertion → face; parsed once, not per frame. */
    private static final Map<String, NpcFace> NPC_FACES = new HashMap<>();

    /**
     * Whose face {@code {npc_head}} shows: an NPC's skin setting and model, taken when the text is displayed. A mob-model
     * NPC shows its skin setting too — mob textures have no face in a known place, and it is what the NPC panel shows.
     */
    public record NpcFace(SkinSource skin, ModelType model) {
        /** The face shown when no NPC is known: the default skin's. */
        public static final NpcFace DEFAULT = new NpcFace(SkinSource.Default.STEVE, ModelType.AUTO);

        /** An NPC entity's face; null for anything else, a missing entity included. */
        public static @Nullable NpcFace of(@Nullable Entity entity) {
            return entity instanceof NpcEntity npc ? new NpcFace(npc.data().skin(), npc.data().model()) : null;
        }
    }

    /**
     * A face as one insertion-safe token, {@code type:model:value} with the value URL-encoded, so no {@code |}, {@code ;}
     * or {@code :} of a URL or name can split an insertion: {@code default:auto:steve}, {@code url:slim:https%3A%2F%2F…}.
     */
    static String faceToken(NpcFace face) {
        String value = switch (face.skin()) {
            case SkinSource.Default d -> d.name();
            case SkinSource.Player p -> p.name();
            case SkinSource.Url u -> u.url();
        };
        return face.skin().type().name().toLowerCase(Locale.ROOT) + ":" + face.model().name().toLowerCase(Locale.ROOT) + ":"
                + URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** The face a {@link #faceToken} names; the default face for anything malformed. */
    static NpcFace parseFace(String token) {
        String[] p = token.split(":", 3);
        if (p.length < 3) return NpcFace.DEFAULT;
        try {
            ModelType model = ModelType.valueOf(p[1].toUpperCase(Locale.ROOT));
            String value = URLDecoder.decode(p[2], StandardCharsets.UTF_8);
            SkinSource skin = switch (SkinSource.Type.valueOf(p[0].toUpperCase(Locale.ROOT))) {
                case DEFAULT -> new SkinSource.Default(value);
                case PLAYER -> new SkinSource.Player(value);
                case URL -> new SkinSource.Url(value);
            };
            return new NpcFace(skin, model);
        } catch (IllegalArgumentException e) { // an unknown type or model, or a broken escape
            return NpcFace.DEFAULT;
        }
    }

    /** One stack, or an item tag whose items take turns; {@code light} is its light level in the world. */
    private static final class Icon {
        static final Icon NONE = new Icon(ItemStack.EMPTY, null, 1, PlaceholderArgs.MAX_LIGHT);

        final ItemStack stack;
        final @Nullable ItemPlaceholders.Ref tag;
        final int count;
        final int light;
        private List<Item> items = List.of();
        private long itemsSecond = Long.MIN_VALUE;
        private ItemStack shown = ItemStack.EMPTY;

        Icon(ItemStack stack, @Nullable ItemPlaceholders.Ref tag, int count, int light) {
            this.stack = stack;
            this.tag = tag;
            this.count = count;
            this.light = light;
        }

        @Nullable ResourceLocation tagId() { return tag == null ? null : tag.id(); }

        ItemStack current() {
            if (tag == null) return stack;
            long second = Util.getMillis() / 1000;
            if (second != itemsSecond) {
                // Read whole once a second, never size and element separately: in singleplayer a /reload rebinds
                // the tag from the server thread, and two reads within a frame could see different contents.
                itemsSecond = second;
                items = tag.tagItems();
            }
            if (items.isEmpty()) return ItemStack.EMPTY;
            Item item = items.get((int) (second % items.size()));
            if (shown.isEmpty() || shown.getItem() != item) shown = new ItemStack(item, count);
            return shown;
        }
    }

    /**
     * A parsed block: an item icon, a texture, the viewer's head or an NPC's face, its written size (0 = the natural one)
     * and position.
     */
    private record Block(@Nullable Icon icon, @Nullable ResourceLocation texture, boolean head, @Nullable NpcFace face,
                         int count, int width, int height, String position) {
        static final Block NONE = new Block(null, null, false, null, 1, 0, 0, "center");

        boolean fit() { return "fit".equals(position); }
    }

    private record Hit(float x0, float y0, float x1, float y1, ItemStack stack, @Nullable CanvasNode node,
                       @Nullable ResourceLocation tag) {}
    private static final List<Hit> HITS = new ArrayList<>();
    private static boolean collecting;

    public static void register() {
        TextNode.inlineRenderer(new TextNode.InlineRenderer() {
            @Override
            public boolean matches(Style style) { return FONT.equals(style.getFont()); }

            @Override
            public float lineHeight(TextNode node, Style style) { return InlineIcons.lineHeight(style, wrapWidth(node, style)); }

            @Override
            public void draw(CanvasRenderContext ctx, TextNode node, Style style, float x, float y, float advance) {
                InlineIcons.draw(ctx, node, style, x, y, advance, new TextNode.Line(x, advance, y, SIZE), 0);
            }

            @Override
            public void draw(CanvasRenderContext ctx, TextNode node, Style style, float x, float y, float advance, TextNode.Line line) {
                InlineIcons.draw(ctx, node, style, x, y, advance, line, wrapWidth(node, style));
            }
        });
    }

    /** A node's wrap width in the font pixels of the run a glyph of this style is in; 0 when it does not wrap. */
    private static float wrapWidth(TextNode node, Style style) {
        return node.maxWidth() > 0 ? (int) (node.maxWidth() / node.scale()) / TextNode.runScale(style) : 0;
    }

    // ---------------------------------------------------------------- text pass

    /** A run of the output: text, or one glyph; a block glyph needs a line of its own. */
    private static final class Piece {
        String text;
        final Style style;
        final boolean block;

        Piece(String text, Style style, boolean block) {
            this.text = text;
            this.style = style;
            this.block = block;
        }
    }

    /** {@link #apply(Component, boolean, int)} for wrapped text, where sized placeholders become blocks. */
    public static Component apply(Component text) {
        return apply(text, true);
    }

    /** {@link #apply(Component, boolean, int)} with items at the default light level, for text never drawn in the world. */
    public static Component apply(Component text, boolean blocks) {
        return apply(text, blocks, DEFAULT_ITEM_LIGHT);
    }

    /** {@link #apply(Component, boolean, int, NpcFace)} with no NPC known: {@code {npc_head}} shows the default face. */
    public static Component apply(Component text, boolean blocks, int itemLight) {
        return apply(text, blocks, itemLight, null);
    }

    /**
     * Replace placeholders that name something with icon and image glyphs; everything else stays as written.
     *
     * @param blocks    whether a sized placeholder becomes a block on its own line. False for one-line text (options,
     *                  speaker names, progress labels), where every placeholder is drawn inline at line height.
     * @param itemLight the light level (0–15) of items without one written, where the text is drawn in the world.
     * @param npc       the NPC who is talking, whose face {@code {npc_head}} shows; null for none (the default face).
     */
    public static Component apply(Component text, boolean blocks, int itemLight, @Nullable NpcFace npc) {
        String s = text.getString();
        if (!s.contains("{item:") && !s.contains("{image:") && !s.contains(PlayerHeadPlaceholders.OPENING)
                && !s.contains(NpcHeadPlaceholders.OPENING)) return text;
        int light = Math.max(0, Math.min(itemLight, PlaceholderArgs.MAX_LIGHT));
        // The face's token once per text, not per placeholder.
        String face = s.contains(NpcHeadPlaceholders.OPENING) ? faceToken(npc != null ? npc : NpcFace.DEFAULT) : null;
        List<Piece> pieces = new ArrayList<>();
        text.visit((style, str) -> {
            split(pieces, str, style, blocks, light, face);
            return Optional.<Void>empty();
        }, Style.EMPTY);
        onOwnLines(pieces);
        MutableComponent out = Component.empty();
        for (Piece p : pieces) if (!p.text.isEmpty()) out.append(Component.literal(p.text).withStyle(p.style));
        return out;
    }

    private static void split(List<Piece> pieces, String s, Style style, boolean blocks, int itemLight, @Nullable String face) {
        Matcher m = INLINE.matcher(s);
        int last = 0;
        while (m.find()) {
            List<Piece> parts = m.group(3) != null ? head(m.group(4), style, blocks, "npc_head".equals(m.group(3)) ? face : null)
                    : "item".equals(m.group(1)) ? item(m.group(2), m.group(4), style, blocks, itemLight)
                    : image(m.group(2), m.group(4), style, blocks);
            if (parts.isEmpty()) continue;
            if (m.start() > last) pieces.add(new Piece(s.substring(last, m.start()), style, false));
            pieces.addAll(parts);
            last = m.end();
        }
        if (last < s.length()) pieces.add(new Piece(s.substring(last), style, false));
    }

    /**
     * Give every block a line of its own: the spaces next to it go, and a line break is added on each side unless the
     * text already breaks there, starts or ends. So {@code "Look:\n {image:…|64x64}"} and {@code "Look: {image:…|64x64}"}
     * lay out alike, with no blank line.
     */
    private static void onOwnLines(List<Piece> pieces) {
        for (int i = 0; i < pieces.size(); i++) {
            if (!pieces.get(i).block) continue;
            int before = i - 1;
            while (before >= 0 && !pieces.get(before).block) {
                Piece p = pieces.get(before);
                p.text = stripTrailingSpaces(p.text);
                if (!p.text.isEmpty()) break;
                before--;
            }
            if (before >= 0 && (pieces.get(before).block || !pieces.get(before).text.endsWith("\n"))) {
                pieces.add(i, new Piece("\n", Style.EMPTY, false));
                i++;
            }
            int after = i + 1;
            while (after < pieces.size() && !pieces.get(after).block) {
                Piece p = pieces.get(after);
                p.text = stripLeadingSpaces(p.text);
                if (!p.text.isEmpty()) break;
                after++;
            }
            if (after < pieces.size() && (pieces.get(after).block || !pieces.get(after).text.startsWith("\n"))) {
                pieces.add(i + 1, new Piece("\n", Style.EMPTY, false));
            }
        }
    }

    private static String stripTrailingSpaces(String s) {
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == ' ') end--;
        return s.substring(0, end);
    }

    private static String stripLeadingSpaces(String s) {
        int start = 0;
        while (start < s.length() && s.charAt(start) == ' ') start++;
        return s.substring(start);
    }

    /** An item's glyph (and count); nothing when it names no item, so the placeholder stays as written. */
    private static List<Piece> item(String raw, String args, Style style, boolean blocks, int itemLight) {
        ItemPlaceholders.Ref ref = ItemPlaceholders.parse(raw, args).filter(ItemPlaceholders.Ref::resolves).orElse(null);
        if (ref == null) return List.of();
        int light = ref.light().orElse(itemLight);
        if (blocks && ref.block()) {
            int w = ref.size().map(PlaceholderArgs.Size::width).orElse(0), h = ref.size().map(PlaceholderArgs.Size::height).orElse(0);
            String position = ref.position().orElse("center");
            String insertion = BLOCK_PREFIX + "item|" + ref.written() + "|" + ref.count() + "|" + w + "|" + h + "|" + position + "|" + light;
            return List.of(new Piece(blockGlyph(w > 0 ? w : ITEM_BLOCK_SIZE, position), glyphStyle(style, insertion), true));
        }
        Piece glyph = new Piece(ITEM_GLYPH, glyphStyle(style, ITEM_PREFIX + ref.written() + "|" + ref.count() + "|" + light), false);
        return ref.count() > 1 ? List.of(glyph, new Piece("x" + ref.count(), style, false)) : List.of(glyph);
    }

    /** An image's glyph; nothing when this client has no such texture. */
    private static List<Piece> image(String raw, String args, Style style, boolean blocks) {
        ImagePlaceholders.Ref ref = ImagePlaceholders.parse(raw, args).orElse(null);
        InlineTextures.Info info = ref == null ? null : InlineTextures.info(ref.texture()).orElse(null);
        if (info == null) return List.of();
        if (blocks && ref.block()) {
            int w = ref.size().map(PlaceholderArgs.Size::width).orElse(0), h = ref.size().map(PlaceholderArgs.Size::height).orElse(0);
            String position = ref.position().orElse("center");
            String insertion = BLOCK_PREFIX + "image|" + ref.texture() + "|1|" + w + "|" + h + "|" + position;
            return List.of(new Piece(blockGlyph(w > 0 ? w : info.frameWidth(), position), glyphStyle(style, insertion), true));
        }
        return List.of(new Piece(Character.toString(IMAGE_GLYPH_BASE + imageAdvance(info.aspect())),
                glyphStyle(style, IMAGE_PREFIX + ref.texture()), false));
    }

    /**
     * A head: always a glyph, square like an item icon. The viewer's own ({@code face} null) decides its skin when
     * drawn; an NPC's carries its {@link #faceToken}.
     */
    private static List<Piece> head(String args, Style style, boolean blocks, @Nullable String face) {
        HeadPlaceholders.Ref ref = HeadPlaceholders.parse(args);
        if (blocks && ref.block()) {
            int w = ref.size().map(PlaceholderArgs.Size::width).orElse(0), h = ref.size().map(PlaceholderArgs.Size::height).orElse(0);
            String position = ref.position().orElse("center");
            String insertion = BLOCK_PREFIX + (face == null ? "head|-" : "npc_head|" + face) + "|1|" + w + "|" + h + "|" + position;
            return List.of(new Piece(blockGlyph(w > 0 ? w : HEAD_BLOCK_SIZE, position), glyphStyle(style, insertion), true));
        }
        return List.of(new Piece(Character.toString(IMAGE_GLYPH_BASE + imageAdvance(1f)),
                glyphStyle(style, face == null ? HEAD_INSERTION : NPC_HEAD_PREFIX + face), false));
    }

    /**
     * A block's glyph: as wide as the block where the width is known (capped at the widest glyph; the block itself
     * shrinks to the wrap width anyway). A {@code fit} block's width comes from the text it lands in, so its glyph
     * takes no room.
     */
    private static String blockGlyph(float width, String position) {
        int advance = "fit".equals(position) ? 1 : Math.max(1, Math.min(Math.round(width), MAX_IMAGE_ADVANCE));
        return Character.toString(IMAGE_GLYPH_BASE + advance);
    }

    /** Glyph advance for an image of this aspect: its width at line height, capped for very wide ones, plus padding. */
    static int imageAdvance(float aspect) {
        int width = Math.round(SIZE * aspect);
        return Math.max(1, Math.min(width, MAX_IMAGE_ADVANCE - 2 * IMAGE_PAD)) + 2 * IMAGE_PAD;
    }

    private static Style glyphStyle(Style style, String insertion) {
        return TextSize.withPayload(style.withBold(false).withFont(FONT), insertion);
    }

    private static Icon icon(String insertion) {
        return ICONS.computeIfAbsent(insertion, k -> {
            String[] parts = k.substring(ITEM_PREFIX.length()).split("\\|");
            int count = parts.length > 1 ? Math.max(1, digits(parts[1], 1)) : 1;
            int light = parts.length > 2 ? Math.min(digits(parts[2], DEFAULT_ITEM_LIGHT), PlaceholderArgs.MAX_LIGHT) : DEFAULT_ITEM_LIGHT;
            ItemPlaceholders.Ref ref = ItemPlaceholders.parse(parts[0], "").orElse(null);
            if (ref == null) return Icon.NONE;
            return ref.tag() ? new Icon(ItemStack.EMPTY, ref, count, light)
                    : new Icon(ItemPlaceholders.Ref.of(ref.id(), count).stack(), null, count, light);
        });
    }

    private static Block block(String insertion) {
        return BLOCKS.computeIfAbsent(insertion, k -> {
            String[] p = k.substring(BLOCK_PREFIX.length()).split("\\|");
            if (p.length < 6) return Block.NONE;
            int count = Math.max(1, digits(p[2], 1)), w = digits(p[3], 0), h = digits(p[4], 0);
            String position = PlaceholderArgs.POSITIONS.contains(p[5]) ? p[5] : "center";
            if ("item".equals(p[0])) {
                String light = p.length > 6 ? p[6] : String.valueOf(DEFAULT_ITEM_LIGHT);
                Icon icon = icon(ITEM_PREFIX + p[1] + "|" + count + "|" + light);
                return icon == Icon.NONE ? Block.NONE : new Block(icon, null, false, null, count, w, h, position);
            }
            if ("head".equals(p[0])) return new Block(null, null, true, null, 1, w, h, position);
            if ("npc_head".equals(p[0])) return new Block(null, null, false, parseFace(p[1]), 1, w, h, position);
            ResourceLocation texture = "image".equals(p[0]) ? ResourceLocation.tryParse(p[1]) : null;
            return texture == null ? Block.NONE : new Block(null, texture, false, null, 1, w, h, position);
        });
    }

    private static int digits(String s, int fallback) {
        return s.matches("\\d{1,4}") ? Integer.parseInt(s) : fallback;
    }

    // ---------------------------------------------------------------- blocks

    /** A block's size in font pixels within a wrap width (0: none), or null when there is nothing to draw. */
    private static float @Nullable [] blockSize(Block b, float wrapWidth) {
        float naturalW, naturalH;
        if (b.texture() != null) {
            InlineTextures.Info info = InlineTextures.info(b.texture()).orElse(null);
            if (info == null) return null;
            naturalW = info.frameWidth();
            naturalH = info.frameHeight();
        } else if (b.icon() != null) {
            naturalW = naturalH = ITEM_BLOCK_SIZE;
        } else if (b.head() || b.face() != null) {
            naturalW = naturalH = HEAD_BLOCK_SIZE;
        } else {
            return null;
        }
        return fitBlock(b.width() > 0 ? b.width() : naturalW, b.height() > 0 ? b.height() : naturalH, b.fit(), wrapWidth);
    }

    /** Stretched across the wrap width for {@code fit}, or shrunk to it when wider; the proportions stay either way. */
    static float[] fitBlock(float width, float height, boolean fit, float wrapWidth) {
        if (wrapWidth > 0 && (fit || width > wrapWidth)) return new float[] { wrapWidth, height * wrapWidth / width };
        return new float[] { width, height };
    }

    /** The line height a marked glyph needs: a block's height and its padding; 0 for everything drawn inline. */
    private static float lineHeight(Style style, float wrapWidth) {
        String insertion = TextSize.payload(style.getInsertion());
        if (insertion == null || !insertion.startsWith(BLOCK_PREFIX)) return 0;
        float[] size = blockSize(block(insertion), wrapWidth);
        return size == null ? 0 : size[1] + 2 * BLOCK_PAD;
    }

    // ---------------------------------------------------------------- drawing

    private static void draw(CanvasRenderContext ctx, @Nullable CanvasNode node, Style style, float x, float y, float advance,
                             TextNode.Line line, float wrapWidth) {
        String insertion = TextSize.payload(style.getInsertion());
        // Dialog text is a full text component, so a hand-written style can carry this font with any insertion:
        // anything malformed draws nothing rather than throwing inside the render loop.
        if (insertion == null) return;
        if (insertion.startsWith(ITEM_PREFIX)) drawItem(ctx, node, icon(insertion), x + advance / 2, y + SIZE / 2, SIZE, 0);
        else if (insertion.startsWith(IMAGE_PREFIX)) drawInlineImage(ctx, insertion, x, y, advance);
        else if (insertion.equals(HEAD_INSERTION)) drawHead(ctx, skinTexture(), x + (advance - SIZE) / 2, y, SIZE, SIZE);
        else if (insertion.startsWith(NPC_HEAD_PREFIX)) {
            NpcFace face = NPC_FACES.computeIfAbsent(insertion, k -> parseFace(k.substring(NPC_HEAD_PREFIX.length())));
            drawHead(ctx, NpcSkins.texture(face.skin(), face.model()), x + (advance - SIZE) / 2, y, SIZE, SIZE);
        }
        else if (insertion.startsWith(BLOCK_PREFIX)) drawBlock(ctx, node, block(insertion), line, wrapWidth);
    }

    private static void drawBlock(CanvasRenderContext ctx, @Nullable CanvasNode node, Block b, TextNode.Line line, float wrapWidth) {
        float[] size = blockSize(b, wrapWidth);
        if (size == null) return;
        float w = size[0], h = size[1];
        float x = switch (b.position()) {
            case "left", "fit" -> line.boxX();
            case "right" -> line.boxX() + line.boxWidth() - w;
            default -> line.boxX() + (line.boxWidth() - w) / 2;
        };
        float y = line.top() + BLOCK_PAD;
        if (b.texture() != null) {
            InlineTextures.Info info = InlineTextures.info(b.texture()).orElse(null);
            if (info != null) drawImage(ctx, b.texture(), info, x, y, w, h);
        } else if (b.icon() != null) {
            drawItem(ctx, node, b.icon(), x + w / 2, y + h / 2, Math.min(w, h), b.count());
        } else if (b.head()) {
            drawHead(ctx, skinTexture(), x, y, w, h);
        } else if (b.face() != null) {
            drawHead(ctx, NpcSkins.texture(b.face().skin(), b.face().model()), x, y, w, h);
        }
    }

    /**
     * An item model centered on {@code (cx, cy)}, {@code size} font pixels across; with {@code count} above one, the
     * stack count where the hotbar puts it.
     */
    private static void drawItem(CanvasRenderContext ctx, @Nullable CanvasNode node, Icon icon, float cx, float cy, float size, int count) {
        ItemStack stack = icon.current();
        if (stack.isEmpty()) return;
        GuiGraphics g = ctx.graphics();
        PoseStack pose = ctx.pose();
        Minecraft mc = Minecraft.getInstance();
        ctx.flush(); // item models draw with their own layers; keep text drawn before them in front order
        ctx.nextZ(); // reserve a layer, so whatever the canvas draws next lands in front of the icon
        pose.pushPose();
        // The pose already sits at the drawing text's depth, so step forward from there: an absolute nextZ() on top
        // of it would count the depth twice and float the icon over popups drawn later.
        pose.translate(cx, cy, CanvasRenderContext.Z_STEP);
        BakedModel model = mc.getItemRenderer().getModel(stack, mc.level, null, 0);
        if (g != null) {
            // Not GuiGraphics.renderItem: it lifts items ~150 GUI-depth units, so a popup or panel drawn later
            // (a picker over the text editor) would be punched through by the icon. The depth squash touches
            // positions only; normals, and so the model's lighting, stay as vanilla draws them.
            pose.scale(size, -size, size);
            // Squashed to the depth an 8-pixel icon gets whatever the size: scaled with a big block, the model's
            // front would cover its own count label and its back sink into the panel behind the text.
            pose.last().pose().scale(1, 1, HUD_DEPTH * SIZE / size);
            boolean flat = !model.usesBlockLight();
            if (flat) Lighting.setupForFlatItems();
            mc.getItemRenderer().render(stack, ItemDisplayContext.GUI, false, pose, ctx.buffers(),
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, model);
            ctx.flush();
            if (flat) Lighting.setupFor3DItems();
            if (collecting) record(pose.last().pose(), stack, node, icon.tagId());
        } else {
            // In the world one canvas unit is a font pixel; flatten the model's depth so a block icon
            // neither sinks into the panel behind it nor towers out of the bubble.
            pose.translate(0, 0, size * 0.125f);
            // Lit like its HUD icon rather than by the world: the HUD's light directions turned into the world the
            // way the canvas turns the model, so the shading doesn't change as the player walks around the bubble.
            Matrix3f canvasToWorld = new Matrix3f(pose.last().normal());
            pose.scale(size, -size, size);
            pose.last().pose().scale(1, 1, 0.25f); // positions only: the normals, and so the shading, stay the HUD's
            // A see-through bubble shows its panel and text through walls; its icons must come along.
            var buffers = ctx.depthTest() ? ctx.buffers()
                    : net.ledok.vectorlib.client.render.primitive.VectorRenderTypes.seeThroughItems(ctx.buffers());
            float[] color = RenderSystem.getShaderColor().clone();
            float brightness = Math.max(0, Math.min(icon.light, PlaceholderArgs.MAX_LIGHT)) / (float) PlaceholderArgs.MAX_LIGHT;
            try {
                lightLikeHud(canvasToWorld, model.usesBlockLight());
                RenderSystem.setShaderColor(color[0] * brightness, color[1] * brightness, color[2] * brightness, color[3]);
                mc.getItemRenderer().render(stack, ItemDisplayContext.GUI, false, pose, buffers,
                        ctx.light(), OverlayTexture.NO_OVERLAY, model);
                ctx.flush(); // drawn now, while the lights and brightness are set
            } finally {
                // Always put the game's state back: a modded item renderer that throws is logged and skipped by the
                // render event, and a dimmed shader color left behind would darken the rest of the frame, and the next.
                RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
                if (mc.level != null && mc.level.effects().constantAmbientLight()) Lighting.setupNetherLevel();
                else Lighting.setupLevel();
            }
        }
        pose.popPose();
        ctx.flush();
        if (count > 1) drawCount(ctx, count, cx + size / 2, cy + size / 2, size);
    }

    /** Set the shader's lights to the HUD's item lights, turned from canvas space into the world. */
    private static void lightLikeHud(Matrix3f canvasToWorld, boolean blockLight) {
        Matrix4f hud = blockLight ? HUD_3D_LIGHTS : HUD_FLAT_LIGHTS;
        RenderSystem.setShaderLights(
                canvasToWorld.transform(hud.transformDirection(LIGHT_0, new Vector3f())).normalize(),
                canvasToWorld.transform(hud.transformDirection(LIGHT_1, new Vector3f())).normalize());
    }

    /** A block item's stack count at its bottom right, sized with the icon as the hotbar sizes it with a slot. */
    private static void drawCount(CanvasRenderContext ctx, int count, float right, float bottom, float size) {
        Font font = ctx.font();
        String label = String.valueOf(count);
        ctx.nextZ();
        PoseStack pose = ctx.pose();
        pose.pushPose();
        // In front of the model: the HUD squashes it into one layer step; in the world it stands a quarter of its size.
        float z = ctx.graphics() != null ? 2 * CanvasRenderContext.Z_STEP : size * 0.25f + 2 * CanvasRenderContext.Z_STEP;
        pose.translate(right, bottom, z);
        float k = size / 16;
        pose.scale(k, k, 1);
        font.drawInBatch(label, 1 - font.width(label), -7, 0xFFFFFFFF, true, pose.last().pose(), ctx.buffers(),
                ctx.depthTest() ? Font.DisplayMode.NORMAL : Font.DisplayMode.SEE_THROUGH, 0, ctx.light());
        pose.popPose();
        ctx.flush();
    }

    private static void drawInlineImage(CanvasRenderContext ctx, String insertion, float x, float y, float advance) {
        ResourceLocation texture = IMAGES.computeIfAbsent(insertion,
                k -> Optional.ofNullable(ResourceLocation.tryParse(k.substring(IMAGE_PREFIX.length())))).orElse(null);
        InlineTextures.Info info = texture == null ? null : InlineTextures.info(texture).orElse(null);
        float room = advance - 2 * IMAGE_PAD;
        if (info == null || room <= 0) return;
        // Line height with the width by aspect; an image too wide for its glyph shrinks to fit rather than squashing.
        float w = Math.min(room, SIZE * info.aspect());
        float h = Math.min(SIZE, w / info.aspect());
        drawImage(ctx, texture, info, x + (advance - w) / 2, y + (SIZE - h) / 2, w, h);
    }

    /** One textured quad showing the texture's current frame. */
    private static void drawImage(CanvasRenderContext ctx, ResourceLocation texture, InlineTextures.Info info,
                                  float x, float y, float w, float h) {
        ctx.nextZ(); // reserve a layer, so whatever the canvas draws next lands in front of the image
        // Relative to the text's depth, which the pose carries (see drawItem).
        quad(ctx, texture, info.uv(info.frameAt(Util.getMillis())), x, y, w, h, CanvasRenderContext.Z_STEP);
    }

    /**
     * A face with its hat layer a step in front. The skin is looked up per draw: the client keeps the player's skin at
     * hand, and {@link NpcSkins#texture} an NPC's (the default one until either has loaded), so this is a field read or
     * cached map lookup, never a download.
     */
    private static void drawHead(CanvasRenderContext ctx, ResourceLocation skin, float x, float y, float w, float h) {
        ctx.nextZ();
        ctx.nextZ(); // two layers: face, then hat
        quad(ctx, skin, FACE_UV, x, y, w, h, CanvasRenderContext.Z_STEP);
        quad(ctx, skin, HAT_UV, x, y, w, h, 2 * CanvasRenderContext.Z_STEP);
    }

    /** This client's own skin; the default one where there is no player yet. */
    private static ResourceLocation skinTexture() {
        var player = Minecraft.getInstance().player;
        return player != null ? player.getSkin().texture() : DefaultPlayerSkin.getDefaultTexture();
    }

    /** A textured quad of the {@code uv} rectangle ({@code u0, v0, u1, v1}) at depth {@code z} over the text's. */
    private static void quad(CanvasRenderContext ctx, ResourceLocation texture, float[] uv, float x, float y, float w, float h, float z) {
        PoseStack.Pose pose = ctx.pose().last();
        // The canvas' textured type follows its depth test, so a see-through bubble shows the image through walls.
        VertexConsumer vc = ctx.textured(texture);
        vc.addVertex(pose, x, y, z).setUv(uv[0], uv[1]).setColor(-1);
        vc.addVertex(pose, x, y + h, z).setUv(uv[0], uv[3]).setColor(-1);
        vc.addVertex(pose, x + w, y + h, z).setUv(uv[2], uv[3]).setColor(-1);
        vc.addVertex(pose, x + w, y, z).setUv(uv[2], uv[1]).setColor(-1);
    }

    /** Remember the icon's screen rect: the model's unit square around the pose origin. */
    private static void record(Matrix4f m, ItemStack stack, @Nullable CanvasNode node, @Nullable ResourceLocation tag) {
        Vector4f a = m.transform(new Vector4f(-0.5f, -0.5f, 0, 1));
        Vector4f b = m.transform(new Vector4f(0.5f, 0.5f, 0, 1));
        HITS.add(new Hit(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.max(a.x, b.x), Math.max(a.y, b.y), stack, node, tag));
    }

    // ---------------------------------------------------------------- tooltips

    /** Start remembering where HUD icons are drawn this frame (forgets the last frame's). */
    public static void beginFrame() {
        HITS.clear();
        collecting = true;
    }

    /**
     * Stop collecting and show the tooltip of the icon under the mouse, if any. {@code underPointer} says whether
     * the text node that drew an icon is really what the pointer is over — not covered by a popup, not a line
     * clipped out of a scroll panel.
     */
    public static void renderTooltip(GuiGraphics g, Font font, int mouseX, int mouseY, Predicate<CanvasNode> underPointer) {
        collecting = false;
        for (int i = HITS.size() - 1; i >= 0; i--) {
            Hit h = HITS.get(i);
            if (mouseX < h.x0() || mouseX >= h.x1() || mouseY < h.y0() || mouseY >= h.y1()) continue;
            if (h.node() != null && !underPointer.test(h.node())) continue;
            g.pose().pushPose();
            // Same lift as VectorLib's canvas tooltips, above anything a canvas draws.
            g.pose().translate(0, 0, net.ledok.vectorlib.client.presentation.CanvasTooltips.Z);
            if (h.tag() != null) {
                List<Component> lines = new ArrayList<>(Screen.getTooltipFromItem(Minecraft.getInstance(), h.stack()));
                lines.add(Component.literal("#" + h.tag()).withStyle(ChatFormatting.DARK_GRAY));
                g.renderTooltip(font, lines, h.stack().getTooltipImage(), mouseX, mouseY);
            } else {
                g.renderTooltip(font, h.stack(), mouseX, mouseY);
            }
            g.pose().popPose();
            return;
        }
    }
}
