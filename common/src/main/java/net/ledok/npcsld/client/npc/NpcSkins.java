package net.ledok.npcsld.client.npc;

import com.mojang.authlib.GameProfile;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.npc.ModelType;
import net.ledok.npcsld.npc.SkinSource;
import net.ledok.npcsld.client.dialog.InlineTextures;
import net.ledok.npcsld.util.ImagePlaceholders;
import net.ledok.vectorlib.platform.Services;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.HttpTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.SkullBlockEntity;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side skin resolution and caching. Lookups are asynchronous; until resolved the default skin is used.
 * URL skins are cached on disk in {@code config/npcs_ld/skin_cache/}.
 */
public final class NpcSkins {
    /** Resolved texture + whether the skin says it is slim. */
    public record Resolved(ResourceLocation texture, boolean slim) {}

    public static final Set<String> DEFAULT_NAMES = Set.of("steve", "alex", "ari", "efe", "kai", "makena", "noor", "sunny", "zuri");
    private static final ResourceLocation STEVE_WIDE = ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png"),
            STEVE_SLIM = ResourceLocation.withDefaultNamespace("textures/entity/player/slim/steve.png");
    /** Stands in for a skin that isn't there, or not yet; which file it is depends on the model it goes on. */
    private static final Resolved STEVE = new Resolved(STEVE_WIDE, false);

    private static final Map<SkinSource, Resolved> RESOLVED = new ConcurrentHashMap<>();
    private static final SkinTries TRIES = new SkinTries();

    private NpcSkins() {}

    /** Texture and slimness for a skin source given the NPC's model preference. */
    public static Resolved resolve(SkinSource source, ModelType model) {
        Resolved r = RESOLVED.get(source);
        if (r == null || TRIES.open(source)) ask(source);
        if (r == null) r = source instanceof SkinSource.Default d ? defaultSkin(d, model) : STEVE;
        boolean slim = switch (model) {
            case AUTO -> r.slim();
            case CLASSIC -> false;
            case SLIM -> true;
        };
        // Default skins exist in both widths; pick the file matching the final model.
        if (source instanceof SkinSource.Default d) {
            return new Resolved(defaultTexture(d.name(), slim), slim);
        }
        return new Resolved(r == STEVE ? steve(slim) : r.texture(), slim);
    }

    /** Names like {@code my_pack:npc/baker} and the texture files they mean, by the rules of {@code {image:}}. */
    private static final Map<String, Optional<ResourceLocation>> PACK_TEXTURES = new ConcurrentHashMap<>();

    /** Default skins' textures, wide then slim, made once per name. */
    private static final Map<SkinSource.Default, ResourceLocation[]> DEFAULT_TEXTURES = new ConcurrentHashMap<>();

    /**
     * Just the texture {@link #resolve} would give, for drawing every frame (an NPC's face in dialog text): nothing is
     * allocated once a source has been seen, and a Player or URL lookup is started once, as {@code resolve} does —
     * the default skin shows until it has loaded.
     */
    public static ResourceLocation texture(SkinSource source, ModelType model) {
        if (source instanceof SkinSource.Default d && d.name().indexOf(':') >= 0) return defaultTexture(d.name(), defaultSkinSlim(d, model));
        if (source instanceof SkinSource.Default d) {
            ResourceLocation[] both = DEFAULT_TEXTURES.computeIfAbsent(d,
                    k -> new ResourceLocation[] { defaultTexture(k.name(), false), defaultTexture(k.name(), true) });
            return both[defaultSkinSlim(d, model) ? 1 : 0];
        }
        Resolved r = RESOLVED.get(source);
        if (r == null || TRIES.open(source)) ask(source);
        return r == null ? steve(model == ModelType.SLIM) : r.texture();
    }

    /** Look the skin up, unless that was done a short while ago. */
    private static void ask(SkinSource source) {
        if (source instanceof SkinSource.Default || !TRIES.begin(source, Util.getMillis())) return;
        if (source instanceof SkinSource.Player p) startPlayerLookup(p);
        else if (source instanceof SkinSource.Url u) startDownload(u);
    }

    private static ResourceLocation steve(boolean slim) { return slim ? STEVE_SLIM : STEVE_WIDE; }

    private static boolean defaultSkinSlim(SkinSource.Default d, ModelType model) {
        return model == ModelType.SLIM || (model == ModelType.AUTO && d.name().equalsIgnoreCase("alex"));
    }

    private static Resolved defaultSkin(SkinSource.Default d, ModelType model) {
        boolean slim = model == ModelType.SLIM || (model == ModelType.AUTO && d.name().equalsIgnoreCase("alex"));
        return new Resolved(defaultTexture(d.name(), slim), slim);
    }

    private static ResourceLocation defaultTexture(String name, boolean slim) {
        if (name.indexOf(':') >= 0) {
            // Read once per resource reload; a client without the pack sees Steve, not a missing texture.
            ResourceLocation own = PACK_TEXTURES.computeIfAbsent(name,
                    k -> Optional.ofNullable(ResourceLocation.tryParse(k)).map(ImagePlaceholders::texturePath)).orElse(null);
            return own != null && InlineTextures.info(own).isPresent() ? own : steve(slim);
        }
        String n = DEFAULT_NAMES.contains(name.toLowerCase(Locale.ROOT)) ? name.toLowerCase(Locale.ROOT) : "steve";
        return ResourceLocation.withDefaultNamespace("textures/entity/player/" + (slim ? "slim" : "wide") + "/" + n + ".png");
    }

    private static void startPlayerLookup(SkinSource.Player p) {
        boolean[] found = { false };
        SkullBlockEntity.fetchGameProfile(p.name()).thenCompose(opt -> {
            // Without its textures it is only what the game makes up when Mojang doesn't answer.
            found[0] = opt.isPresent() && opt.get().getProperties().containsKey("textures");
            GameProfile profile = opt.orElseGet(() -> new GameProfile(java.util.UUID.nameUUIDFromBytes(
                    ("OfflinePlayer:" + p.name()).getBytes(StandardCharsets.UTF_8)), p.name()));
            return Minecraft.getInstance().getSkinManager().getOrLoad(profile);
        }).whenComplete((skin, err) -> {
            if (err != null || skin == null) {
                NpcsLd.LOGGER.warn("Could not load skin for player '{}'", p.name(), err);
            } else if (found[0] || TRIES.open(p)) { // a stand-in that nobody waits for any more would stay for good
                RESOLVED.put(p, new Resolved(skin.texture(), skin.model() == PlayerSkin.Model.SLIM));
                if (found[0]) TRIES.end(p);
            }
        });
    }

    private static void startDownload(SkinSource.Url u) {
        ResourceLocation id = NpcsLd.id("skins/" + sha1(u.url()));
        File cacheFile = cacheFile(u);
        cacheFile.getParentFile().mkdirs();
        // HttpTexture downloads off-thread, processes legacy 64x32 skins, and registers itself when ready.
        HttpTexture texture = new HttpTexture(cacheFile, u.url(), DefaultPlayerSkin.getDefaultTexture(), true, () -> {
            RESOLVED.put(u, new Resolved(id, false));
            TRIES.end(u);
        });
        Minecraft.getInstance().getTextureManager().register(id, texture);
    }

    private static File cacheFile(SkinSource.Url u) {
        return Services.PLATFORM.getConfigDirectory().resolve(NpcsLd.MOD_ID).resolve("skin_cache").resolve(sha1(u.url()) + ".png").toFile();
    }

    /** Drop cached lookups (e.g. after a skin was changed and should be re-fetched). */
    public static void invalidate(SkinSource source) {
        RESOLVED.remove(source);
        TRIES.end(source);
        if (source instanceof SkinSource.Url u) cacheFile(u).delete(); // or the old picture would come from there
    }

    /** What didn't load is asked for anew on the next server. */
    public static void onDisconnected() {
        TRIES.endAll().forEach(RESOLVED::remove);
    }

    private static String sha1(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
