package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.util.MarkdownText;
import net.ledok.npcsld.util.MarkdownText.Flag;
import net.ledok.npcsld.util.TextSize;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The text editor's toolbar edits: emphasis toggles read from the parser, color and size spans, headings. */
class MarkdownEditingTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static void assertEdit(String text, int s, int e, MarkdownEditing.Edit edit) {
        assertEquals(text, edit.text());
        assertEquals(s, edit.selStart(), "selection start");
        assertEquals(e, edit.selEnd(), "selection end");
    }

    /** The flags each shown character has, as a string of letters per char ('-' for none). */
    private static String flags(String markdown) {
        MarkdownText.Glyphs g = MarkdownText.glyphs(markdown);
        StringBuilder out = new StringBuilder();
        for (int k = 0; k < g.length(); k++) {
            if (k > 0) out.append(' ');
            int f = g.flags()[k];
            out.append(g.chars().charAt(k)).append(':');
            if (f == 0) out.append('-');
            for (Flag flag : Flag.values()) if ((f & 1 << flag.ordinal()) != 0) out.append(flag.name().charAt(0));
        }
        return out.toString();
    }

    @Test
    void toggleAddsAndRemovesEachMarker() {
        for (Flag f : Flag.values()) {
            String m = MarkdownEditing.marker(f);
            MarkdownEditing.Edit on = MarkdownEditing.toggle("hello", 0, 5, f);
            assertEdit(m + "hello" + m, m.length(), m.length() + 5, on);
            assertEdit("hello", 0, 5, MarkdownEditing.toggle(on.text(), on.selStart(), on.selEnd(), f));
        }
    }

    @Test
    void removingSplitsTheEnclosingRun() {
        assertEdit("**hello** world", 10, 15, MarkdownEditing.toggle("**hello world**", 8, 13, Flag.BOLD));
        assertEdit("hello **world**", 0, 5, MarkdownEditing.toggle("**hello world**", 2, 7, Flag.BOLD));
    }

    @Test
    void boldItalicRunGivesUpOnlyItsShare() {
        assertEdit("*a*", 1, 2, MarkdownEditing.toggle("***a***", 3, 4, Flag.BOLD));
        assertEdit("**a**", 2, 3, MarkdownEditing.toggle("***a***", 3, 4, Flag.ITALIC));
    }

    @Test
    void addingMergesWithTouchingAndOverlappingRuns() {
        assertEdit("**ab**", 3, 4, MarkdownEditing.toggle("**a**b", 5, 6, Flag.BOLD));
        assertEdit("**ab c**", 3, 6, MarkdownEditing.toggle("**ab** c", 3, 8, Flag.BOLD));
        // Partly bold selection: made bold as a whole, no inner markers left.
        assertEdit("**a b c**", 2, 7, MarkdownEditing.toggle("a **b** c", 0, 9, Flag.BOLD));
    }

    @Test
    void selectionIsTrimmedAndSplitPerLine() {
        assertEdit(" *hi* ", 2, 4, MarkdownEditing.toggle(" hi ", 0, 4, Flag.ITALIC));
        assertEdit("**one**\n**two**", 2, 13, MarkdownEditing.toggle("one\ntwo", 0, 7, Flag.BOLD));
        assertEdit("one\ntwo", 0, 7, MarkdownEditing.toggle("**one**\n**two**", 2, 13, Flag.BOLD));
    }

    @Test
    void caretInsertsOrRemovesAnEmptyPair() {
        assertEdit("a****b", 3, 3, MarkdownEditing.toggle("ab", 1, 1, Flag.BOLD));
        assertEdit("ab", 1, 1, MarkdownEditing.toggle("a****b", 3, 3, Flag.BOLD));
        // A caret inside an empty bold pair is not an empty italic pair.
        assertEdit("******", 3, 3, MarkdownEditing.toggle("****", 2, 2, Flag.ITALIC));
    }

    @Test
    void resultIsCheckedAgainstTheParser() {
        // Next to a literal underscore the new "__" would make a literal "___" run: rewritten canonically instead.
        MarkdownEditing.Edit edit = MarkdownEditing.toggle("a_b", 2, 3, Flag.UNDERLINE);
        assertEquals("a:- _:- b:U", flags(edit.text()));
        assertEquals("b", edit.text().substring(edit.selStart(), edit.selEnd()));
        // Touching another style's marker: whatever is written, it shows exactly the intended styles.
        MarkdownEditing.Edit touching = MarkdownEditing.toggle("*a*b", 3, 4, Flag.BOLD);
        assertEquals("a:I b:B", flags(touching.text()));
        for (MarkdownText.Emphasis x : MarkdownText.emphasis(touching.text())) {
            assertTrue(x.openStart() < x.openEnd() && x.closeStart() < x.closeEnd());
        }
    }

    @Test
    void placeholdersAndEscapesStayWhole() {
        assertEdit("Hello **{player}**", 8, 16, MarkdownEditing.toggle("Hello {player}", 7, 13, Flag.BOLD));
        assertEdit("Hi {#ff8800}{player}{/}", 12, 20, MarkdownEditing.color("Hi {player}", 4, 10, 0xFF8800));
        assertEdit("5{#ff8800}\\*3{/}", 10, 13, MarkdownEditing.color("5\\*3", 2, 4, 0xFF8800));
    }

    @Test
    void colorWrapsReplacesAndUnwraps() {
        MarkdownEditing.Edit c = MarkdownEditing.color("hi", 0, 2, 0xFF8800);
        assertEdit("{#ff8800}hi{/}", 9, 11, c);
        assertEquals(0xFF8800, MarkdownEditing.colorAt(c.text(), 9, 11).getAsInt());
        assertEquals(0xFF8800, MarkdownEditing.colorAt(c.text(), 0, 14).getAsInt());
        assertEdit("{#00ff00}hi{/}", 9, 11, MarkdownEditing.color(c.text(), 9, 11, 0x00FF00));
        assertEdit("hi", 0, 2, MarkdownEditing.uncolor(c.text(), 9, 11));
        assertNull(MarkdownEditing.uncolor("hi", 0, 2));
        assertEdit("h{#ff8800}{/}i", 10, 10, MarkdownEditing.color("hi", 1, 1, 0xFF8800));
        assertEdit("# {#ff8800}Title{/}", 11, 16, MarkdownEditing.color("# Title", 0, 7, 0xFF8800));
        // No trimming: spans don't need to touch the text.
        assertEdit("a{#123456} b {/}c", 10, 13, MarkdownEditing.color("a b c", 1, 4, 0x123456));
    }

    @Test
    void sizeSpans() {
        MarkdownEditing.Edit s = MarkdownEditing.size("x", 0, 1, 1.50);
        assertEdit("{size:1.5}x{/}", 10, 11, s);
        assertEquals(1.5, MarkdownEditing.sizeAt(s.text(), 10, 11).getAsDouble());
        assertEdit("{size:2}x{/}", 8, 9, MarkdownEditing.size(s.text(), 10, 11, 2.0));
        assertEdit("x", 0, 1, MarkdownEditing.unsize(s.text(), 10, 11));
        // A color span inside a size span is not the size span around the selection.
        assertTrue(MarkdownEditing.sizeAt("{size:2}{#ff0000}x{/}{/}", 17, 18).isEmpty());
    }

    @Test
    void headings() {
        assertEdit("# a\nb", 2, 2, MarkdownEditing.heading("a\nb", 0, 0, TextSize.Heading.H1));
        assertEdit("a\nb", 0, 0, MarkdownEditing.heading("# a\nb", 2, 2, TextSize.Heading.H1));
        assertEdit("## a", 3, 4, MarkdownEditing.heading("# a", 2, 3, TextSize.Heading.H2));
        assertEdit("x", 0, 1, MarkdownEditing.heading("-# x", 3, 4, null));
        assertEdit("### a\n\n### b", 4, 12, MarkdownEditing.heading("a\n\nb", 0, 4, TextSize.Heading.H3));
        // A selection ending at the start of a line doesn't touch that line.
        assertEdit("-# a\nb", 3, 5, MarkdownEditing.heading("a\nb", 0, 2, TextSize.Heading.SUB));
        // "####" and markers not at a line start are no headings.
        assertEdit("# #### x", 2, 2, MarkdownEditing.heading("#### x", 0, 0, TextSize.Heading.H1));
    }
}
