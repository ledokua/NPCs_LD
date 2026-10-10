package net.ledok.npcsld.client.dialog;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.util.Placeholders;
import net.ledok.vectorlib.text.TextSize;
import net.minecraft.SharedConstants;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.FormattedCharSequence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** A {@code {t:}} key the server didn't know is answered by this client's translations, as Markdown — and nothing else is touched. */
class ClientLangTextTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private Language original;

    @BeforeEach
    void remember() { original = Language.getInstance(); }

    @AfterEach
    void restore() { Language.inject(original); }

    private static void inject(Map<String, String> table) {
        Language.inject(new Language() {
            @Override public String getOrDefault(String key, String fallback) { return table.getOrDefault(key, fallback); }
            @Override public boolean has(String key) { return table.containsKey(key); }
            @Override public boolean isDefaultRightToLeft() { return false; }
            @Override public FormattedCharSequence getVisualOrder(FormattedText text) { return FormattedCharSequence.EMPTY; }
        });
    }

    private static List<Map.Entry<String, Style>> runs(Component c) {
        List<Map.Entry<String, Style>> out = new ArrayList<>();
        c.visit((style, str) -> {
            if (!str.isEmpty()) out.add(Map.entry(str, style));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    @Test
    void aMarkerResolvesAsMarkdownInsideItsRun() {
        inject(Map.of("greet", "**Hi** there"));
        Component line = Component.literal("> ").withStyle(s -> s.withItalic(true)).append(Placeholders.langMarker("greet"));
        Component resolved = ClientLangText.resolve(line);
        assertEquals("> Hi there", resolved.getString());
        var runs = runs(resolved);
        assertEquals("Hi", runs.get(1).getKey());
        assertTrue(runs.get(1).getValue().isBold() && runs.get(1).getValue().isItalic(), "the value's bold on the line's italic");
        assertFalse(runs.get(2).getValue().isBold());
        assertTrue(runs.get(2).getValue().isItalic());
    }

    @Test
    void otherTranslatablesAreNeverTouched() {
        inject(Map.of("item.minecraft.diamond", "**Diamond**", "k", "**k**"));
        for (Component c : List.of(Component.translatable("item.minecraft.diamond"), Component.translatableWithFallback("k", "k"),
                Component.translatableWithFallback("k", "other"), Component.literal("{t:k}"),
                Component.translatable("npcs_ld.dialog.continue"))) {
            assertSame(c, ClientLangText.resolve(c), c::toString);
        }
    }

    @Test
    void anUnknownKeyShowsAsWritten() {
        inject(Map.of());
        assertEquals("say {t:nobody.knows}", ClientLangText.resolve(Component.literal("say ").append(Placeholders.langMarker("nobody.knows"))).getString());
    }

    @Test
    void sizesMergeWithTheSurroundingRun() {
        inject(Map.of("sized", "{size:2}a{/}"));
        Component muted = Component.empty().setStyle(TextSize.with(Style.EMPTY, new TextSize.Size(TextSize.Heading.SUB, null)))
                .append(Placeholders.langMarker("sized"));
        Component resolved = ClientLangText.resolve(muted);
        assertEquals(Optional.of(new TextSize.Size(TextSize.Heading.SUB, "2")), TextSize.of(runs(resolved).get(0).getValue()));
    }

    @Test
    void anotherLanguageDropsTheCache() {
        inject(Map.of("greet", "Hello"));
        assertEquals("Hello", ClientLangText.resolve(Placeholders.langMarker("greet")).getString());
        inject(Map.of("greet", "Привіт"));
        assertEquals("Привіт", ClientLangText.resolve(Placeholders.langMarker("greet")).getString());
    }
}
