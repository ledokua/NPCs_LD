package net.ledok.npcsld.util;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The {@code {image:minecraft:item/diamond_sword}} placeholder: a texture drawn in dialog text (see the client's
 * {@code InlineIcons}) — inline at line height with its width following the texture's aspect, or, written with a
 * size or position ({@code |64x64|center}), as a block on a line of its own. The id names a texture file; the
 * {@code textures/} folder and the {@code .png} may be left out, so {@code minecraft:item/diamond_sword} and
 * {@code minecraft:textures/item/diamond_sword.png} are the same image. Textures live in resource packs, which the
 * server does not have: it only checks how a placeholder is written, and a texture a client lacks stays as written.
 */
public final class ImagePlaceholders {
    private ImagePlaceholders() {}

    public static final Pattern PATTERN = Pattern.compile("\\{image:([^|{}\\s]+)((?:\\|[^|{}]*)*)}");

    private static final String FOLDER = "textures/";
    private static final String EXTENSION = ".png";

    /** A parsed placeholder; {@code texture} is the full file path ({@code minecraft:textures/item/diamond_sword.png}). */
    public record Ref(ResourceLocation texture, Optional<PlaceholderArgs.Size> size, Optional<String> position,
                      List<String> unknownArgs) {
        /** Written with a size or position: meant as a block on its own line. */
        public boolean block() { return size.isPresent() || position.isPresent(); }
    }

    /** The reference at the matcher's current match, or empty when the id is not a valid resource location. */
    public static Optional<Ref> parse(Matcher m) {
        return parse(m.group(1), m.group(2));
    }

    /**
     * @param raw  the texture id as written.
     * @param args the text after it: empty, or starting with {@code |}.
     */
    public static Optional<Ref> parse(String raw, String args) {
        ResourceLocation id = ResourceLocation.tryParse(raw);
        if (id == null) return Optional.empty();
        PlaceholderArgs a = PlaceholderArgs.parse(args, false);
        return Optional.of(new Ref(texturePath(id), a.size(), a.position(), a.unknown()));
    }

    /** The texture file an id names: {@code textures/} and {@code .png} added where they were left out. */
    public static ResourceLocation texturePath(ResourceLocation id) {
        String path = id.getPath();
        if (!path.startsWith(FOLDER)) path = FOLDER + path;
        if (!path.endsWith(EXTENSION)) path = path + EXTENSION;
        return ResourceLocation.fromNamespaceAndPath(id.getNamespace(), path);
    }

    /**
     * The shortest way to write a texture file: {@code minecraft:item/diamond_sword}. Stays in full where the short
     * form would name a different file (a {@code textures/textures/} folder).
     */
    public static String shortForm(ResourceLocation texture) {
        String path = texture.getPath();
        if (!path.startsWith(FOLDER) || !path.endsWith(EXTENSION)) return texture.toString();
        String inner = path.substring(FOLDER.length(), path.length() - EXTENSION.length());
        if (inner.isEmpty() || inner.startsWith(FOLDER) || inner.endsWith(EXTENSION)) return texture.toString();
        return texture.getNamespace() + ":" + inner;
    }

    /**
     * Validator messages for the {@code {image:}} placeholders in this text, each distinct message once.
     *
     * @param surface where the text is shown: vanilla chat, action bar and title cannot draw images at all, and
     *                one-line text draws them inline whatever size is written.
     */
    public static List<String> problems(Component text, PlaceholderArgs.Surface surface) {
        String s = text.getString();
        if (!s.contains("{image:")) return List.of();
        List<String> out = new ArrayList<>();
        Matcher m = PATTERN.matcher(s);
        int matched = 0;
        while (m.find()) {
            matched++;
            String written = m.group();
            if (surface == PlaceholderArgs.Surface.CHAT) {
                add(out, written + ": chat, action bar and title messages cannot show images — it will show as written");
                continue;
            }
            Optional<Ref> parsed = parse(m);
            if (parsed.isEmpty()) {
                add(out, written + ": '" + m.group(1) + "' is not a valid texture path — it will show as written");
                continue;
            }
            for (String a : parsed.get().unknownArgs()) {
                add(out, written + ": unknown argument '" + a + "' — use 64x64 for a size, left/center/right/fit for a position");
            }
            String block = surface.blockProblem(written);
            if (parsed.get().block() && block != null) add(out, block);
        }
        int written = 0;
        for (int i = s.indexOf("{image:"); i >= 0; i = s.indexOf("{image:", i + 1)) written++;
        if (written > matched) {
            add(out, "an {image:…} placeholder is malformed (not closed with }, or a space or { inside it) — it will show as written");
        }
        return out;
    }

    private static void add(List<String> out, String message) {
        if (!out.contains(message)) out.add(message);
    }
}
