package net.ledok.npcsld.dialog.runtime;

import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.network.EditorPayloads;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The server's lang table is split into payload-sized chunks that reassemble exactly. */
class LangChunksTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    @Test
    void chunksReassembleInOrderWithFlags() {
        Map<String, String> table = new LinkedHashMap<>();
        for (int i = 0; i < 1000; i++) table.put("key." + i, "value number " + i);
        List<EditorPayloads.LangTable> chunks = EditorServer.langChunks(table, 4096);
        assertTrue(chunks.size() > 1, "a small byte budget must split the table");
        List<String> keys = new ArrayList<>(), values = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            EditorPayloads.LangTable c = chunks.get(i);
            assertEquals(i == 0, c.first());
            assertEquals(i == chunks.size() - 1, c.last());
            assertEquals(c.keys().size(), c.values().size());
            keys.addAll(c.keys());
            values.addAll(c.values());
        }
        assertEquals(List.copyOf(table.keySet()), keys);
        assertEquals(List.copyOf(table.values()), values);
    }

    @Test
    void emptyTableIsOneCompleteChunkAndOversizedEntriesAreSkipped() {
        List<EditorPayloads.LangTable> empty = EditorServer.langChunks(Map.of(), 4096);
        assertEquals(1, empty.size());
        assertTrue(empty.get(0).first() && empty.get(0).last() && empty.get(0).keys().isEmpty());

        Map<String, String> table = new LinkedHashMap<>();
        table.put("ok", "fine");
        table.put("k".repeat(EditorPayloads.LangTable.MAX_KEY + 1), "too long a key");
        List<EditorPayloads.LangTable> chunks = EditorServer.langChunks(table, 4096);
        assertEquals(List.of("ok"), chunks.get(0).keys());
    }
}
