package net.ledok.npcsld.dialog;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.ledok.npcsld.NpcsLd;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The table the editor's {t:} picker gets must resolve every key exactly like a dialog line would. */
class ServerLangTableTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    @Test
    void tableForFollowsLookupPrecedence(@TempDir Path dir) throws Exception {
        ServerLang lang = ServerLang.get();
        try {
            Map<ResourceLocation, JsonElement> datapack = Map.of(
                    ResourceLocation.fromNamespaceAndPath("test", "en_us"),
                    JsonParser.parseString("{\"a\":\"dp en\",\"b\":\"dp en\",\"c\":\"dp en\"}"),
                    ResourceLocation.fromNamespaceAndPath("test", "uk_ua"),
                    JsonParser.parseString("{\"a\":\"dp uk\"}"));
            lang.apply(datapack, null, null);
            Files.writeString(dir.resolve("en_us.json"), "{\"b\":\"local en\"}");
            Files.writeString(dir.resolve("uk_ua.json"), "{\"c\":\"local uk\"}");
            lang.setLocalDir(dir);
            lang.reloadLocal();

            assertEquals(Map.of("a", "dp uk", "b", "local en", "c", "local uk"), lang.tableFor("uk_UA"));
            assertEquals(Map.of("a", "dp en", "b", "local en", "c", "dp en"), lang.tableFor("en_us"));
            assertEquals(List.of("a", "b", "c"), List.copyOf(lang.tableFor("en_us").keySet()), "sorted by key");
        } finally {
            lang.setLocalDir(null);
            lang.apply(Map.of(), null, null);
        }
    }
}
