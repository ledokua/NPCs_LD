package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.EditorPayloads;
import net.ledok.vectorlib.text.MarkdownText;
import net.ledok.vectorlib.text.TextSize;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Translation keys for the editor: the server's npc_lang table — fetched from the server in this player's
 * language, so it is what players get — and this client's own lang files (vanilla, mods, resource packs). Feeds
 * the {@code {t:}} picker and the text editor's preview. Server values are Markdown, parsed once per table.
 */
public final class LangKeys {
    private LangKeys() {}

    /**
     * One pickable key. {@code text} is the raw value (Markdown for server keys); {@code search} is the lowercased key
     * and text on one line, so filtering does no per-keystroke work.
     */
    public record Entry(String key, String text, boolean server, String search) {}

    private static Map<String, String> server = Map.of();
    private static @Nullable Map<String, String> incoming;
    private static int serverVersion;
    /** Parsed server values by key, and their one-line forms by raw value; cleared with the table. */
    private static final Map<String, Component> parsed = new HashMap<>();
    private static final Map<String, Component> flat = new HashMap<>();

    /** The client's lang files, read once per resource reload: keyed by the {@link Language} instance they fed. */
    private static @Nullable Language clientSource;
    private static @Nullable CompletableFuture<Map<String, String>> clientTable;
    private static @Nullable List<Entry> entries;
    private static int entriesVersion = -1;
    private static @Nullable Language entriesSource;

    /** Ask the server for its table (again): authors extract new keys while editing. */
    public static void request() {
        DialogNetwork.INSTANCE.sendToServer(new EditorPayloads.RequestLang());
    }

    public static void onTable(EditorPayloads.LangTable chunk) {
        if (chunk.first() || incoming == null) incoming = new HashMap<>();
        for (int i = 0; i < Math.min(chunk.keys().size(), chunk.values().size()); i++) {
            incoming.put(chunk.keys().get(i), chunk.values().get(i));
        }
        if (chunk.last()) {
            server = Map.copyOf(incoming);
            incoming = null;
            parsed.clear();
            flat.clear();
            serverVersion++;
        }
    }

    /** The server's text for a key, as the editor last fetched it, parsed as Markdown. */
    public static Optional<Component> serverText(String key) {
        String raw = server.get(key);
        if (raw == null) return Optional.empty();
        return Optional.of(parsed.computeIfAbsent(key, k -> MarkdownText.parse(raw)));
    }

    /**
     * A server entry's text for a one-line row: parsed, sizes dropped, and newlines shown as spaces inside the runs —
     * so "Title\n# Sub" reads "Title Sub" with the heading parsed rather than a literal "# ".
     */
    public static Component flatText(Entry entry) {
        return flat.computeIfAbsent(entry.text(), raw -> spaced(TextSize.strip(MarkdownText.parse(raw))));
    }

    private static Component spaced(Component c) {
        MutableComponent out = c.getContents() instanceof PlainTextContents.LiteralContents lit
                ? Component.literal(lit.text().replace('\n', ' '))
                : c.plainCopy();
        out.setStyle(c.getStyle());
        for (Component sib : c.getSiblings()) out.append(spaced(sib));
        return out;
    }

    /** Bumped whenever a new server table arrives. */
    public static int serverVersion() { return serverVersion; }

    /** Leaving the world: the next server may have other tables. */
    public static void clear() {
        server = Map.of();
        incoming = null;
        parsed.clear();
        flat.clear();
        serverVersion++;
        clientSource = null;
        clientTable = null;
        entries = null;
        entriesSource = null;
    }

    /**
     * Every key — the server's first (they win over a client key of the same name, as in dialogs), each group
     * sorted. The client's lang files are read off the render thread the first time after a resource reload;
     * {@code onReady} always runs on the client thread.
     */
    public static void entries(Consumer<List<Entry>> onReady) {
        Language lang = Language.getInstance();
        int version = serverVersion;
        if (entries != null && entriesVersion == version && entriesSource == lang) {
            onReady.accept(entries);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (clientTable == null || clientSource != lang) {
            clientSource = lang;
            String selected = mc.getLanguageManager().getSelected();
            ResourceManager resources = mc.getResourceManager();
            clientTable = CompletableFuture.supplyAsync(() -> readClientLang(resources, selected), Util.backgroundExecutor())
                    .exceptionally(t -> {
                        NpcsLd.LOGGER.warn("Could not read the client's lang files for the editor", t);
                        return Map.of();
                    });
        }
        Map<String, String> serverNow = server;
        clientTable.thenApplyAsync(client -> build(serverNow, client), Util.backgroundExecutor())
                .thenAcceptAsync(built -> {
                    if (version == serverVersion && Language.getInstance() == lang) {
                        entries = built;
                        entriesVersion = version;
                        entriesSource = lang;
                    }
                    onReady.accept(built);
                }, mc);
    }

    /** What {@code ClientLanguage.loadFrom} reads: en_us, then the selected language over it, packs in order. */
    private static Map<String, String> readClientLang(ResourceManager resources, String selected) {
        Map<String, String> out = new HashMap<>();
        List<String> codes = "en_us".equals(selected) ? List.of("en_us") : List.of("en_us", selected);
        for (String code : codes) {
            for (String namespace : resources.getNamespaces()) {
                ResourceLocation id = ResourceLocation.tryBuild(namespace, "lang/" + code + ".json");
                if (id == null) continue;
                for (Resource resource : resources.getResourceStack(id)) {
                    try (InputStream in = resource.open()) {
                        Language.loadFromJson(in, out::put);
                    } catch (Exception e) {
                        NpcsLd.LOGGER.debug("Skipping lang file {} from {}: {}", id, resource.sourcePackId(), e.toString());
                    }
                }
            }
        }
        return out;
    }

    private static List<Entry> build(Map<String, String> server, Map<String, String> client) {
        List<Entry> out = new ArrayList<>(server.size() + client.size());
        new TreeMap<>(server).forEach((k, v) -> out.add(entry(k, v, true)));
        new TreeMap<>(client).forEach((k, v) -> {
            if (!server.containsKey(k)) out.add(entry(k, v, false));
        });
        return out;
    }

    private static Entry entry(String key, String text, boolean server) {
        return new Entry(key, text, server, (key + " " + text.replace('\n', ' ')).toLowerCase(Locale.ROOT));
    }
}
