package net.ledok.npcsld.client.editor;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.npc.NpcPose;
import net.ledok.vectorlib.platform.Services;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/** Personal pose files: {@code config/npcs_ld/poses/*.json} on this client, shared between NPCs and worlds. */
public final class PoseLibrary {
    private PoseLibrary() {}

    private static Path dir() {
        return Services.PLATFORM.getConfigDirectory().resolve(NpcsLd.MOD_ID).resolve("poses");
    }

    public static List<String> list() {
        return new ArrayList<>(net.ledok.npcsld.util.LocalFiles.scanJson(dir(), false).keySet());
    }

    /** The name a pose is kept under, which is what has to be free. */
    static String fileName(String name) { return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_"); }

    public static void save(String name, NpcPose pose) throws IOException {
        Path file = net.ledok.npcsld.util.LocalFiles.file(dir(), fileName(name));
        JsonElement json = NpcPose.CODEC.encodeStart(JsonOps.INSTANCE, pose).getOrThrow();
        net.ledok.npcsld.util.LocalFiles.write(file, DialogManager.GSON.toJson(json));
    }

    public static void delete(String name) {
        try {
            Files.deleteIfExists(net.ledok.npcsld.util.LocalFiles.file(dir(), name));
        } catch (IOException e) {
            NpcsLd.LOGGER.error("Failed to delete pose {}", name, e);
        }
    }

    public static Optional<NpcPose> load(String name) {
        try {
            Path file = net.ledok.npcsld.util.LocalFiles.file(dir(), name);
            JsonElement json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            return NpcPose.CODEC.parse(JsonOps.INSTANCE, json)
                    .resultOrPartial(err -> NpcsLd.LOGGER.error("Bad pose {}: {}", file, err));
        } catch (IOException | RuntimeException e) { // no JSON at all, too
            NpcsLd.LOGGER.error("Failed to read pose {}", name, e);
            return Optional.empty();
        }
    }
}
