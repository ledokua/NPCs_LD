package net.ledok.npcsld.util;

import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The {@code {item:minecraft:diamond_sword}} placeholder; {@code {item:#minecraft:logs}} names an item tag instead
 * (shown cycling through its items). Arguments follow {@code |} in any order and are recognized by shape (see
 * {@link PlaceholderArgs}): {@code x12} a count, {@code 64x64} a size, {@code left}/{@code center}/{@code right}/
 * {@code fit} a position, {@code light8} the brightness of the item drawn in the world. In dialog text it is resolved
 * on the client into an item icon (see the client's {@code InlineIcons}); the server only reads it here — to warn
 * about mistakes, and to turn it into a hoverable name in chat, whose renderer cannot draw icons. A placeholder
 * naming nothing is left as written, so typos stay visible.
 */
public final class ItemPlaceholders {
    private ItemPlaceholders() {}

    public static final Pattern PATTERN = Pattern.compile("\\{item:([^|{}\\s]+)((?:\\|[^|{}]*)*)}");

    /** A tag's items listed in its chat hover before "+N more". */
    private static final int HOVER_ITEMS = 8;

    /**
     * A parsed placeholder: an item id, or with {@code tag} set an item tag's id (written with a leading #).
     * {@code light} is the written light level, if any.
     */
    public record Ref(ResourceLocation id, boolean tag, int count, Optional<PlaceholderArgs.Size> size,
                      Optional<String> position, List<String> unknownArgs, OptionalInt light) {
        public static Ref of(ResourceLocation id, int count) {
            return new Ref(id, false, count, Optional.empty(), Optional.empty(), List.of(), OptionalInt.empty());
        }

        /** As written in the placeholder: the id, or {@code #} and the tag id. */
        public String written() { return tag ? "#" + id : id.toString(); }

        public TagKey<Item> tagKey() { return TagKey.create(Registries.ITEM, id); }

        /** The item an id names; a tag reference names none. */
        public Optional<Item> item() {
            if (tag || !BuiltInRegistries.ITEM.containsKey(id)) return Optional.empty();
            return Optional.of(BuiltInRegistries.ITEM.get(id));
        }

        /**
         * A tag's items in tag order; empty for an unknown or empty tag, and for item ids. Read in one pass, so a
         * reload rebinding the tag meanwhile cannot mix two versions of it.
         */
        public List<Item> tagItems() {
            if (!tag) return List.of();
            TagKey<Item> key = tagKey();
            // A tag a /reload dropped keeps its old contents in the registry (only its items forget it), so only
            // items still carrying the tag count: the server then agrees with clients, which drop such a tag.
            return BuiltInRegistries.ITEM.getTag(key)
                    .map(set -> set.stream().filter(h -> h.is(key)).map(Holder::value).toList())
                    .orElse(List.of());
        }

        /** Whether there is something to show: the item, or at least one item in the tag. */
        public boolean resolves() { return tag ? !tagItems().isEmpty() : item().isPresent(); }

        /** The stack an item reference shows; empty for tags and unknown ids. */
        public ItemStack stack() {
            return item().map(i -> new ItemStack(i, count)).orElse(ItemStack.EMPTY);
        }

        /** Written with a size or position: meant as a block on its own line. */
        public boolean block() { return size.isPresent() || position.isPresent(); }
    }

    /** The reference at the matcher's current match, or empty when the id is not a valid resource location. */
    public static Optional<Ref> parse(Matcher m) {
        return parse(m.group(1), m.group(2));
    }

    /**
     * @param raw  the item id or {@code #tag} as written.
     * @param args the text after it: empty, or starting with {@code |}.
     */
    public static Optional<Ref> parse(String raw, String args) {
        boolean tag = raw.startsWith("#");
        String idText = tag ? raw.substring(1) : raw;
        ResourceLocation id = idText.isEmpty() ? null : ResourceLocation.tryParse(idText);
        if (id == null) return Optional.empty();
        PlaceholderArgs a = PlaceholderArgs.parse(args, true, true);
        return Optional.of(new Ref(id, tag, a.count(), a.size(), a.position(), a.unknown(), a.light()));
    }

    /** Validator messages for the {@code {item:}} placeholders in wrapped dialog text, each distinct message once. */
    public static List<String> problems(Component text) {
        return problems(text, true);
    }

    public static List<String> problems(Component text, boolean checkTags) {
        return problems(text, checkTags, PlaceholderArgs.Surface.BLOCKS);
    }

    /**
     * @param checkTags false while item tags are not bound yet — a datapack load validates before the tags that load
     *                  with it are — so a tag is not reported missing just because it has not been loaded.
     * @param surface   where the text is shown, which decides whether a size, position or light does anything.
     */
    public static List<String> problems(Component text, boolean checkTags, PlaceholderArgs.Surface surface) {
        String s = text.getString();
        if (!s.contains("{item:")) return List.of();
        List<String> out = new ArrayList<>();
        Matcher m = PATTERN.matcher(s);
        int matched = 0;
        while (m.find()) {
            matched++;
            String written = m.group();
            Optional<Ref> parsed = parse(m);
            if (parsed.isEmpty()) {
                add(out, written + ": '" + m.group(1) + "' is not a valid item id or #tag — it will show as written");
                continue;
            }
            Ref ref = parsed.get();
            if (ref.tag()) {
                if (checkTags && ref.tagItems().isEmpty()) {
                    add(out, written + ": there is no item tag '#" + ref.id() + "', or it is empty — it will show as written");
                }
            } else if (ref.item().isEmpty()) {
                add(out, written + ": there is no item '" + ref.id() + "' — it will show as written");
            }
            for (String a : ref.unknownArgs()) {
                add(out, written + ": unknown argument '" + a + "' — use x12 for a count, 64x64 for a size, "
                        + "left/center/right/fit for a position, light0 to light15 for the brightness in the world");
            }
            String block = surface.blockProblem(written);
            if (ref.block() && block != null) add(out, block);
            String light = surface.lightProblem(written);
            if (ref.light().isPresent() && light != null) add(out, light);
        }
        int written = 0;
        for (int i = s.indexOf("{item:"); i >= 0; i = s.indexOf("{item:", i + 1)) written++;
        if (written > matched) {
            add(out, "an {item:…} placeholder is malformed (not closed with }, or a space or { inside it) — it will show as written");
        }
        return out;
    }

    private static void add(List<String> out, String message) {
        if (!out.contains(message)) out.add(message);
    }

    /**
     * For vanilla surfaces (chat, action bar, title): each {@code {item:}} that names something becomes a
     * hoverable name — the item's {@code [Name]}, or a tag's name with its items on hover — followed by
     * {@code x12} for a count.
     */
    public static Component toChat(Component c) {
        if (!c.getString().contains("{item:")) return c;
        MutableComponent out = c.getContents() instanceof PlainTextContents.LiteralContents lit
                ? split(lit.text(), c.getStyle())
                : c.plainCopy().withStyle(c.getStyle());
        for (Component sib : c.getSiblings()) out.append(toChat(sib));
        return out;
    }

    private static MutableComponent split(String s, Style style) {
        Matcher m = PATTERN.matcher(s);
        MutableComponent out = Component.empty().withStyle(style); // children inherit the run's style
        int last = 0;
        while (m.find()) {
            Ref ref = parse(m).filter(Ref::resolves).orElse(null);
            if (ref == null) continue;
            if (m.start() > last) out.append(Component.literal(s.substring(last, m.start())));
            // The hover carries a single item: the item codec rejects counts above 99, and a text packet that
            // fails to encode disconnects the player (title) or is dropped (chat). The count is printed instead.
            out.append(ref.tag() ? tagName(ref) : ref.stack().copyWithCount(1).getDisplayName());
            if (ref.count() > 1) out.append(Component.literal(" x" + ref.count()));
            last = m.end();
        }
        if (last < s.length()) out.append(Component.literal(s.substring(last)));
        return out;
    }

    /** {@code [Logs]} (the client's tag translation, else {@code #minecraft:logs}) with the tag's items on hover. */
    private static Component tagName(Ref ref) {
        List<Item> items = ref.tagItems();
        MutableComponent hover = Component.empty().append(Component.literal("#" + ref.id()).withStyle(ChatFormatting.GRAY));
        for (int i = 0; i < Math.min(items.size(), HOVER_ITEMS); i++) hover.append("\n").append(items.get(i).getDescription());
        if (items.size() > HOVER_ITEMS) {
            hover.append("\n").append(Component.literal("+" + (items.size() - HOVER_ITEMS) + " more").withStyle(ChatFormatting.DARK_GRAY));
        }
        String key = "tag.item." + ref.id().getNamespace() + "." + ref.id().getPath().replace('/', '.');
        return ComponentUtils.wrapInSquareBrackets(Component.translatableWithFallback(key, "#" + ref.id()))
                .withStyle(st -> st.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover)));
    }
}
