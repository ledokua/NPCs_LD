package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.vectorlib.client.canvas.CanvasGroup;
import net.ledok.vectorlib.client.canvas.Shapes;
import net.ledok.vectorlib.client.canvas.Stroke;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.canvas.widget.Button;
import net.ledok.vectorlib.client.canvas.widget.ScrollPanel;
import net.ledok.vectorlib.client.canvas.widget.Stack;
import net.ledok.vectorlib.client.canvas.widget.TextField;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * A searchable id list popup for resource fields (sounds, advancements, biomes…). The search works like
 * EMI's: space-separated terms all have to appear somewhere in the id, so "zombie step" finds
 * "minecraft:entity.zombie.step".
 */
public final class SuggestionPicker {
    private SuggestionPicker() {}

    private static final int MAX_SHOWN = 100;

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
    public static @org.jetbrains.annotations.Nullable String label(List<String> options, String id) {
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
        String c = candidate.toLowerCase(Locale.ROOT);
        for (String term : query.toLowerCase(Locale.ROOT).split("\\s+")) {
            if (!term.isEmpty() && !c.contains(term)) return false;
        }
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

    /**
     * A multi-select popup: one checkbox row per option, searchable, the chosen ones pinned to the top so
     * a long list never hides what is already picked. {@code onDone} gets the selection in option order.
     */
    public static void openMulti(VectorCanvas canvas, String title, List<String> options, List<String> selected,
                                 Consumer<List<String>> onDone) {
        List<String> all = resolve(options);
        java.util.Set<String> chosen = new java.util.LinkedHashSet<>(selected);
        // Ids that are picked but no longer offered (a spell removed from a pack) still count and still show.
        for (String id : selected) if (!all.contains(id)) all.add(0, id);

        float w = Math.min(320, canvas.width() - 40);
        float h = Math.min(280, canvas.height() - 40);
        CanvasGroup popup = new CanvasGroup();
        popup.at((canvas.width() - w) / 2, (canvas.height() - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of(title).at(8, 8).color(0xFF7DF9FF).shadow(true));
        popup.add(Button.of(16, "✕", canvas::closeTopPopup).size(16, 16)).at(w - 22, 6);

        Stack list = Stack.vertical().spacing(1);
        ScrollPanel scroll = new ScrollPanel(w - 16, h - 78, list);
        float inner = w - 16 - 10;
        TextNode count = TextNode.of("").color(0xFFB0B0B0).scale(0.8f);

        Runnable[] refill = new Runnable[1];
        TextField search = new TextField(w - 16, "", s -> refill[0].run());
        search.size(w - 16, 16);
        popup.add(search).at(8, 24);
        popup.add(scroll).at(8, 44);
        popup.add(count).at(8, h - 24);

        Runnable recount = () -> count.text(chosen.size() + " selected");
        refill[0] = () -> {
            list.clear();
            String q = search.text();
            List<String> ordered = new ArrayList<>();
            for (String o : all) if (chosen.contains(o) && matches(o, q)) ordered.add(o);
            int pinned = ordered.size();
            for (String o : all) if (!chosen.contains(o) && matches(o, q)) ordered.add(o);
            int shown = 0;
            for (String opt : ordered) {
                if (shown >= MAX_SHOWN) break;
                shown++;
                String name = label(options, opt);
                String text = name != null ? name + " §8" + opt : opt;
                list.item(net.ledok.vectorlib.client.canvas.widget.Toggle.of(inner, text, chosen.contains(opt), v -> {
                    if (v) chosen.add(opt); else chosen.remove(opt);
                    recount.run();
                }));
                if (shown == pinned && pinned > 0 && ordered.size() > pinned) list.gap(3);
            }
            if (ordered.size() > shown) list.item(TextNode.of("… " + (ordered.size() - shown) + " more — refine the search").color(0xFF909090).scale(0.75f));
            if (ordered.isEmpty()) list.item(TextNode.of(all.isEmpty() ? "(nothing available here)" : "(no matches)").color(0xFF909090).scale(0.8f));
            list.layout();
            scroll.scrollTo(0);
        };
        recount.run();
        refill[0].run();

        popup.add(Button.of(60, "Clear", () -> { chosen.clear(); recount.run(); refill[0].run(); }).size(60, 16)).at(w - 8 - 60 - 4 - 60, h - 26);
        popup.add(Button.of(60, "Done", () -> {
            List<String> out = new ArrayList<>();
            for (String o : all) if (chosen.contains(o)) out.add(o);
            canvas.closeTopPopup();
            onDone.accept(out);
        }).size(60, 16)).at(w - 8 - 60, h - 26);
        canvas.pushPopup(null, popup);
        canvas.focus(search);
    }

    /** Open the picker popup; picking calls {@code onPick} with the chosen entry and closes the popup. */
    public static void open(VectorCanvas canvas, String title, List<String> options, Consumer<String> onPick) {
        List<String> all = resolve(options);
        float w = Math.min(280, canvas.width() - 40);
        float h = Math.min(240, canvas.height() - 40);
        CanvasGroup popup = new CanvasGroup();
        popup.at((canvas.width() - w) / 2, (canvas.height() - h) / 2);
        popup.add(Shapes.roundRect(0, 0, w, h, 4).fill(0xF8262B33).stroke(Stroke.of(0xFF55606E, 1)));
        popup.add(TextNode.of(title).at(8, 8).color(0xFF7DF9FF).shadow(true));
        popup.add(Button.of(16, "✕", canvas::closeTopPopup).size(16, 16)).at(w - 22, 6);

        Stack list = Stack.vertical().spacing(1);
        ScrollPanel scroll = new ScrollPanel(w - 16, h - 54, list);
        float inner = w - 16 - 10;

        Runnable[] refill = new Runnable[1];
        TextField search = new TextField(w - 16, "", s -> refill[0].run());
        search.size(w - 16, 16);
        popup.add(search).at(8, 24);
        popup.add(scroll).at(8, 44);

        refill[0] = () -> {
            list.clear();
            String q = search.text();
            int shown = 0, total = 0;
            for (String opt : all) {
                if (!matches(opt, q)) continue;
                total++;
                if (shown >= MAX_SHOWN) continue;
                shown++;
                list.item(Button.of(inner, opt, () -> { canvas.closeTopPopup(); onPick.accept(opt); })
                        .align(TextNode.Align.LEFT).size(inner, 13));
            }
            if (total > shown) list.item(TextNode.of("… " + (total - shown) + " more — refine the search").color(0xFF909090).scale(0.75f));
            if (total == 0) list.item(TextNode.of(all.isEmpty() ? "(nothing available here)" : "(no matches)").color(0xFF909090).scale(0.8f));
            list.layout();
            scroll.scrollTo(0);
        };
        refill[0].run();
        canvas.pushPopup(null, popup);
        canvas.focus(search);
    }
}
