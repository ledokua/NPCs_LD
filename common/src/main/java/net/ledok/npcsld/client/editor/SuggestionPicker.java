package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.ledok.vectorlib.client.canvas.widget.Toggle;
import net.ledok.vectorlib.client.canvas.widget.VirtualList;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * A searchable id list popup for resource fields (sounds, advancements, biomes…). The search works like
 * EMI's: space-separated terms all have to appear somewhere in the id or its display name, so "zombie step"
 * finds "minecraft:entity.zombie.step". The list is virtual, so every id is there to scroll through.
 */
public final class SuggestionPicker {
    private SuggestionPicker() {}

    /** Extra {@code @marker} sources, e.g. from mod compat: marker → live option list. */
    private static final java.util.Map<String, java.util.function.Supplier<List<String>>> SOURCES = new java.util.HashMap<>();

    /** Register a marker (with the leading {@code @}) that a form field can name in its options. */
    public static void register(String marker, java.util.function.Supplier<List<String>> source) {
        SOURCES.put(marker, source);
    }

    /** Human-readable names for a marker's ids, shown next to the id in pickers (spell names, quest titles…). */
    private static final java.util.Map<String, java.util.function.Function<String, String>> LABELS = new java.util.HashMap<>();

    public static void register(String marker, java.util.function.Supplier<List<String>> source,
                                java.util.function.Function<String, String> labeler) {
        SOURCES.put(marker, source);
        LABELS.put(marker, labeler);
    }

    /**
     * The display name for {@code id} under the field's markers, or null when none has one. A field may
     * name several markers (reward-or-quest codes); each labeler that knows the id gets a chance.
     */
    public static @Nullable String label(List<String> options, String id) {
        for (String option : options) {
            var l = LABELS.get(option);
            if (l == null) continue;
            try {
                String n = l.apply(id);
                if (n != null && !n.isBlank() && !n.equals(id)) return n;
            } catch (RuntimeException e) { /* try the next marker */ }
        }
        return null;
    }

    // ---------------------------------------------------------------- lists

    public static List<String> splitList(String csv) {
        List<String> out = new ArrayList<>();
        for (String s : csv.split(",")) { String t = s.trim(); if (!t.isEmpty()) out.add(t); }
        return out;
    }

    public static String joinList(List<String> items) { return String.join(", ", items); }

    /** True when every space-separated query term appears in the candidate (case-insensitive). */
    public static boolean matches(String candidate, String query) {
        return matchesTerms(candidate.toLowerCase(Locale.ROOT), terms(query));
    }

    private static String[] terms(String query) {
        return query.toLowerCase(Locale.ROOT).trim().split("\\s+");
    }

    private static boolean matchesTerms(String lowerCandidate, String[] terms) {
        for (String term : terms) if (!term.isEmpty() && !lowerCandidate.contains(term)) return false;
        return true;
    }

    /**
     * Field option lists may hold {@code @markers} instead of (or mixed with) literal options; markers
     * resolve against live game data at open time (the client has no world at class-init time). A field
     * may name several markers — "reward or quest code" offers both lists in one picker.
     */
    public static List<String> resolve(List<String> options) {
        if (options.stream().noneMatch(o -> o.startsWith("@"))) return options;
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (option.startsWith("@")) resolveMarker(option, out);
            else out.add(option);
        }
        out.sort(String::compareTo);
        return out;
    }

    private static void resolveMarker(String marker, List<String> out) {
        Minecraft mc = Minecraft.getInstance();
        switch (marker) {
            case "@sounds" -> BuiltInRegistries.SOUND_EVENT.keySet().forEach(rl -> out.add(rl.toString()));
            case "@advancements" -> {
                if (mc.getConnection() != null) {
                    mc.getConnection().getAdvancements().getTree().nodes()
                            .forEach(n -> out.add(n.holder().id().toString()));
                }
            }
            case "@biomes" -> {
                if (mc.level != null) {
                    mc.level.registryAccess().registryOrThrow(Registries.BIOME).keySet().forEach(rl -> out.add(rl.toString()));
                }
            }
            case "@dimensions" -> {
                if (mc.getConnection() != null) {
                    mc.getConnection().levels().forEach(k -> out.add(k.location().toString()));
                }
            }
            case "@dialogs" -> DialogManager.get().graphs().keySet().forEach(rl -> out.add(rl.toString()));
            case "@attributes" -> BuiltInRegistries.ATTRIBUTE.keySet().forEach(rl -> out.add(rl.toString()));
            case "@menus" -> BuiltInRegistries.MENU.keySet().forEach(rl -> out.add(rl.toString()));
            case "@blocks" -> {
                BuiltInRegistries.BLOCK.keySet().forEach(rl -> out.add(rl.toString()));
                BuiltInRegistries.BLOCK.getTagNames().forEach(t -> out.add("#" + t.location()));
            }
            case "@entity_types" -> {
                BuiltInRegistries.ENTITY_TYPE.keySet().forEach(rl -> out.add(rl.toString()));
                BuiltInRegistries.ENTITY_TYPE.getTagNames().forEach(t -> out.add("#" + t.location()));
            }
            case "@poses" -> {
                out.add("standing");
                out.add("sitting");
                out.add("custom");
                out.addAll(PoseLibrary.list());
            }
            default -> {
                var source = SOURCES.get(marker);
                if (source != null) {
                    try { out.addAll(source.get()); }
                    catch (RuntimeException e) { net.ledok.npcsld.NpcsLd.LOGGER.warn("Suggestion source {} failed: {}", marker, e.toString()); }
                }
            }
        }
    }

    /** An option with its display name and lowercased search text, worked out once per popup. */
    private record Row(String id, @Nullable String name, String search) {
        Component primary() { return Component.literal(name != null ? name : id); }
        @Nullable Component secondary() { return name != null ? Component.literal(id) : null; }
    }

    private static List<Row> rows(List<String> options, List<String> ids) {
        List<Row> out = new ArrayList<>(ids.size());
        for (String id : ids) {
            String name = label(options, id);
            out.add(new Row(id, name, (name != null ? name + " " + id : id).toLowerCase(Locale.ROOT)));
        }
        return out;
    }

    private static CanvasGroup chrome(VectorCanvas canvas, String title, float w, float h) {
        CanvasGroup popup = new CanvasGroup();
        popup.at((canvas.width() - w) / 2, (canvas.height() - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of(title).at(8, 8).color(0xFF7DF9FF).shadow(true));
        popup.add(Button.of(16, "✕", canvas::closeTopPopup).size(16, 16)).at(w - 22, 6);
        return popup;
    }

    /**
     * A multi-select popup: one checkbox row per option, searchable, the chosen ones pinned to the top so
     * a long list never hides what is already picked. {@code onDone} gets the selection in option order.
     */
    public static void openMulti(VectorCanvas canvas, String title, List<String> options, List<String> selected,
                                 Consumer<List<String>> onDone) {
        List<String> ids = new ArrayList<>(resolve(options));
        java.util.Set<String> chosen = new java.util.LinkedHashSet<>(selected);
        // Ids that are picked but no longer offered (a spell removed from a pack) still count and still show.
        java.util.Set<String> offered = new java.util.HashSet<>(ids);
        for (String id : selected) if (offered.add(id)) ids.add(0, id);
        List<Row> all = rows(options, ids);

        float w = Math.min(320, canvas.width() - 40);
        float h = Math.min(280, canvas.height() - 40);
        CanvasGroup popup = chrome(canvas, title, w, h);
        TextNode count = TextNode.of("").color(0xFFB0B0B0).scale(0.8f);
        Runnable recount = () -> count.text(chosen.size() + " selected");

        int[] pinned = { 0 };
        VirtualList<Row> list = new VirtualList<>(w - 16, h - 78, 14, (row, index, rowW) -> {
            Toggle toggle = new Toggle(rowW, row.primary(), chosen.contains(row.id()), v -> {
                if (v) chosen.add(row.id()); else chosen.remove(row.id());
                recount.run();
            }).secondary(row.secondary());
            if (index != pinned[0] || pinned[0] == 0) return toggle;
            CanvasGroup divided = new CanvasGroup(); // a hairline between the pinned picks and the rest
            divided.add(Shapes.rect(0, -1, rowW, 1).fill(0x60FFFFFF));
            divided.add(toggle);
            return divided;
        });
        list.emptyText(Component.literal(all.isEmpty() ? "(nothing available here)" : "(no matches)"));

        Runnable[] refill = new Runnable[1];
        TextField search = new TextField(w - 16, "", s -> refill[0].run());
        search.size(w - 16, 16);
        refill[0] = () -> {
            String[] terms = terms(search.text());
            List<Row> ordered = new ArrayList<>();
            for (Row r : all) if (chosen.contains(r.id()) && matchesTerms(r.search(), terms)) ordered.add(r);
            pinned[0] = ordered.size();
            for (Row r : all) if (!chosen.contains(r.id()) && matchesTerms(r.search(), terms)) ordered.add(r);
            list.items(ordered);
            list.scrollTo(0);
        };
        popup.add(search).at(8, 24);
        popup.add(list).at(8, 44);
        popup.add(count).at(8, h - 24);
        recount.run();
        refill[0].run();

        popup.add(Button.of(60, "Clear", () -> { chosen.clear(); recount.run(); refill[0].run(); }).size(60, 16)).at(w - 8 - 60 - 4 - 60, h - 26);
        popup.add(Button.of(60, "Done", () -> {
            List<String> out = new ArrayList<>();
            for (String id : ids) if (chosen.contains(id)) out.add(id);
            canvas.closeTopPopup();
            onDone.accept(out);
        }).size(60, 16)).at(w - 8 - 60, h - 26);
        canvas.pushPopup(null, popup);
        canvas.focus(search);
    }

    /** Open the picker popup; picking calls {@code onPick} with the chosen entry and closes the popup. */
    public static void open(VectorCanvas canvas, String title, List<String> options, Consumer<String> onPick) {
        List<Row> all = rows(options, resolve(options));
        float w = Math.min(280, canvas.width() - 40);
        float h = Math.min(240, canvas.height() - 40);
        CanvasGroup popup = chrome(canvas, title, w, h);

        VirtualList<Row> list = new VirtualList<>(w - 16, h - 54, 14, (row, index, rowW) ->
                new Button(rowW, 13, row.primary(), () -> { canvas.closeTopPopup(); onPick.accept(row.id()); })
                        .align(TextNode.Align.LEFT).secondary(row.secondary()));
        list.emptyText(Component.literal(all.isEmpty() ? "(nothing available here)" : "(no matches)"));

        Runnable[] refill = new Runnable[1];
        TextField search = new TextField(w - 16, "", s -> refill[0].run());
        search.size(w - 16, 16);
        refill[0] = () -> {
            String[] terms = terms(search.text());
            List<Row> shown = new ArrayList<>();
            for (Row r : all) if (matchesTerms(r.search(), terms)) shown.add(r);
            list.items(shown);
            list.scrollTo(0);
        };
        popup.add(search).at(8, 24);
        popup.add(list).at(8, 44);
        refill[0].run();
        canvas.pushPopup(null, popup);
        canvas.focus(search);
    }
}
