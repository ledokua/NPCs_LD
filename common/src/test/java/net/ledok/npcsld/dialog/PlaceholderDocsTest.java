package net.ledok.npcsld.dialog;

import net.ledok.npcsld.util.PlaceholderCatalog;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Everything the editor's {PH} menu offers is documented for hand-authors and players. */
class PlaceholderDocsTest {
    private static String read(String file) throws IOException {
        Path p = Path.of("").toAbsolutePath();
        while (p != null && !Files.isRegularFile(p.resolve(file))) p = p.getParent();
        assertNotNull(p, file + " not found above " + Path.of("").toAbsolutePath());
        return Files.readString(p.resolve(file));
    }

    @Test
    void everyCatalogPlaceholderIsDocumented() throws IOException {
        String format = read("docs/FORMAT.md");
        String readme = read("README.md");
        for (PlaceholderCatalog.Entry e : PlaceholderCatalog.ENTRIES) {
            // A picker token ("{item:}") is documented with its argument: look for its opening part.
            String written = e.token().endsWith(":}") ? e.token().substring(0, e.token().length() - 1) : e.token();
            for (String token : written.split(" ")) {
                assertTrue(format.contains(token), "docs/FORMAT.md does not mention " + token);
                assertTrue(readme.contains(token), "README.md does not mention " + token);
            }
        }
    }
}
