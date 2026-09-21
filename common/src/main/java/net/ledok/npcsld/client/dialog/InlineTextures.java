package net.ledok.npcsld.client.dialog;

import net.ledok.npcsld.NpcsLd;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * What inline images need to know about textures in the client's resource packs: a texture's size and animation,
 * read once per texture per resource reload (misses remembered too), and for the editor's picker every texture there
 * is, listed off the render thread.
 */
public final class InlineTextures {
    private InlineTextures() {}

    /**
     * A texture's frames. A still image is one frame the size of the file; an animated one (a {@code .png.mcmeta}
     * animation, as block and item textures use) is a grid of frames shown in turn.
     *
     * @param frames      frame indices in play order.
     * @param frameEndsMs when each of them ends, counted from the start of the loop. Long: pack frame times go up to
     *                    {@code Integer.MAX_VALUE} ticks, which overflow an int in milliseconds.
     */
    public record Info(int width, int height, int frameWidth, int frameHeight, int[] frames, long[] frameEndsMs) {
        public int frameCount() { return frames.length; }

        public boolean animated() { return frames.length > 1; }

        public float aspect() { return frameWidth / (float) frameHeight; }

        /** The grid index of the frame showing at {@code millis}. */
        public int frameAt(long millis) {
            long loop = frameEndsMs[frameEndsMs.length - 1];
            if (frames.length == 1 || loop <= 0) return frames[0];
            long t = Math.floorMod(millis, loop);
            for (int i = 0; i < frameEndsMs.length; i++) if (t < frameEndsMs[i]) return frames[i];
            return frames[frames.length - 1];
        }

        /** {@code {u0, v0, u1, v1}} of a frame, counted along the rows of the grid. */
        public float[] uv(int frame) {
            int cols = Math.max(1, width / frameWidth);
            int col = frame % cols, row = frame / cols;
            return new float[] { col * frameWidth / (float) width, row * frameHeight / (float) height,
                    (col + 1) * frameWidth / (float) width, (row + 1) * frameHeight / (float) height };
        }
    }

    private static final Map<ResourceLocation, Optional<Info>> INFO = new HashMap<>();
    private static @Nullable CompletableFuture<List<ResourceLocation>> listing;

    /** Forgets everything on a resource reload: packs may have changed what a path holds. */
    public static final ResourceManagerReloadListener RELOAD = manager -> {
        INFO.clear();
        listing = null;
    };

    /** A texture's size and frames; empty when no pack has it or it is not a readable PNG. Client thread only. */
    public static Optional<Info> info(ResourceLocation texture) {
        return INFO.computeIfAbsent(texture, InlineTextures::read);
    }

    private static Optional<Info> read(ResourceLocation texture) {
        Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(texture);
        if (resource.isEmpty()) return Optional.empty();
        try {
            int[] size;
            try (InputStream in = resource.get().open()) {
                size = pngSize(in);
            }
            if (size == null) return Optional.empty();
            AnimationMetadataSection animation = resource.get().metadata()
                    .getSection(AnimationMetadataSection.SERIALIZER).orElse(null);
            return Optional.of(info(size[0], size[1], animation));
        } catch (IOException | RuntimeException e) {
            NpcsLd.LOGGER.debug("Cannot read texture {} for an inline image: {}", texture, e.toString());
            return Optional.empty();
        }
    }

    /** Frames the way vanilla plays a sprite: listed frames with their times, else every frame in grid order. */
    static Info info(int width, int height, @Nullable AnimationMetadataSection animation) {
        if (animation == null) return still(width, height);
        FrameSize frame = animation.calculateFrameSize(width, height);
        int fw = frame.width(), fh = frame.height();
        if (fw <= 0 || fh <= 0 || fw > width || fh > height) return still(width, height);
        int count = (width / fw) * (height / fh);
        List<int[]> order = new ArrayList<>();
        animation.forEachFrame((index, time) -> {
            if (index >= 0 && index < count) order.add(new int[] { index, Math.max(1, time) });
        });
        if (order.isEmpty()) {
            for (int i = 0; i < count; i++) order.add(new int[] { i, Math.max(1, animation.getDefaultFrameTime()) });
        }
        int[] frames = new int[order.size()];
        long[] ends = new long[order.size()];
        long t = 0;
        for (int i = 0; i < order.size(); i++) {
            frames[i] = order.get(i)[0];
            t += order.get(i)[1] * 50L; // ticks → ms
            ends[i] = t;
        }
        return new Info(width, height, fw, fh, frames, ends);
    }

    private static Info still(int width, int height) {
        return new Info(width, height, width, height, new int[] { 0 }, new long[] { 1 });
    }

    /** Width and height from a PNG's header, or null when the stream is not a PNG. */
    static int @Nullable [] pngSize(InputStream in) throws IOException {
        byte[] head = in.readNBytes(24);
        if (head.length < 24) return null;
        ByteBuffer b = ByteBuffer.wrap(head); // big-endian, as PNG is
        if (b.getLong(0) != 0x89504E470D0A1A0AL || b.getInt(12) != 0x49484452 /* IHDR */) return null;
        int w = b.getInt(16), h = b.getInt(20);
        return w > 0 && h > 0 ? new int[] { w, h } : null;
    }

    /**
     * Every PNG under {@code textures/} in the client's packs, sorted. Listed in the background once per resource
     * reload; {@code onReady} runs on the client thread.
     */
    public static void list(Consumer<List<ResourceLocation>> onReady) {
        Minecraft mc = Minecraft.getInstance();
        if (listing == null) {
            ResourceManager resources = mc.getResourceManager();
            listing = CompletableFuture.supplyAsync(() -> resources.listResources("textures", id -> id.getPath().endsWith(".png"))
                            .keySet().stream().sorted().toList(), Util.backgroundExecutor())
                    .exceptionally(t -> {
                        NpcsLd.LOGGER.warn("Could not list textures for the image picker", t);
                        return List.of();
                    });
        }
        listing.thenAcceptAsync(onReady, mc);
    }
}
