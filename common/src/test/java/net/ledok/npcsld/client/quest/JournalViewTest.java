package net.ledok.npcsld.client.quest;

import com.google.gson.Gson;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.quest.JournalEntry;
import net.ledok.npcsld.quest.JournalEntry.Status;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JournalViewTest {
    private static final UUID GIVER = new UUID(0, 1), OTHER = new UUID(0, 2);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static JournalEntry quest(Status status, String task, int done) {
        return JournalEntry.of(ResourceLocation.parse("test:a"), new JournalEntry.Category("c", Component.empty(), ItemStack.EMPTY),
                        Component.literal("A"), status)
                .giver(Component.literal("Hnat"), new JournalEntry.Place(Optional.empty(), Optional.of(GIVER)))
                .objective(Component.literal(task), done, 5).build();
    }

    @Test
    void aStepForwardIsAChangeAndAStepBackIsNot() {
        JournalEntry old = quest(Status.ACTIVE, "dig", 2);
        assertNull(ClientJournal.change(old, quest(Status.ACTIVE, "dig", 2), 7));
        assertNull(ClientJournal.change(old, quest(Status.ACTIVE, "dig", 1), 7));
        assertEquals(new ClientJournal.Change(false, Set.of(0), 7), ClientJournal.change(old, quest(Status.ACTIVE, "dig", 3), 7));
    }

    @Test
    void takingAQuestAndItsNextPartAreNews() {
        assertTrue(ClientJournal.change(quest(Status.AVAILABLE, "dig", 0), quest(Status.ACTIVE, "dig", 0), 7).quest());
        assertTrue(ClientJournal.change(quest(Status.ACTIVE, "dig", 5), quest(Status.ACTIVE, "bake", 0), 7).quest());
        assertNull(ClientJournal.change(quest(Status.READY, "dig", 5), quest(Status.COMPLETED, "dig", 5), 7));
    }

    @Test
    void marksStandOverWhomeverThePlayerNeeds() {
        assertEquals(QuestMarks.Mark.AVAILABLE, QuestMarks.mark(quest(Status.AVAILABLE, "dig", 0), GIVER));
        assertEquals(QuestMarks.Mark.READY, QuestMarks.mark(quest(Status.READY, "dig", 5), GIVER));
        assertEquals(QuestMarks.Mark.ACTIVE, QuestMarks.mark(quest(Status.ACTIVE, "dig", 1), GIVER));
        assertNull(QuestMarks.mark(quest(Status.LOCKED, "dig", 0), GIVER));
        assertNull(QuestMarks.mark(quest(Status.COMPLETED, "dig", 5), GIVER));
        assertNull(QuestMarks.mark(quest(Status.READY, "dig", 5), OTHER));

        JournalEntry elsewhere = JournalEntry.of(ResourceLocation.parse("test:a"), quest(Status.READY, "dig", 5).category(), Component.literal("A"), Status.READY)
                .giver(Component.literal("Hnat"), new JournalEntry.Place(Optional.empty(), Optional.of(GIVER)))
                .target(new JournalEntry.Place(Optional.empty(), Optional.of(OTHER))).build();
        assertEquals(QuestMarks.Mark.READY, QuestMarks.mark(elsewhere, OTHER));
        assertNull(QuestMarks.mark(elsewhere, GIVER));
    }

    @Test
    void theArrowPointsWhereThePlaceIs() {
        // Yaw 0 looks south (+Z); west (-X) is then to the right.
        assertEquals(0, ClientJournal.way(Vec3.ZERO, 0, new Vec3(0, 0, 10)).turn(), 1e-4);
        assertEquals(Math.PI / 2, ClientJournal.way(Vec3.ZERO, 0, new Vec3(-10, 0, 0)).turn(), 1e-4);
        assertEquals(-Math.PI / 2, ClientJournal.way(Vec3.ZERO, 0, new Vec3(10, 0, 0)).turn(), 1e-4);
        assertEquals(0, ClientJournal.way(Vec3.ZERO, 90, new Vec3(-10, 0, 0)).turn(), 1e-4);
        assertEquals(10, ClientJournal.way(Vec3.ZERO, 0, new Vec3(-10, 0, 0)).metres());
    }

    @Test
    void aHandEditedSettingsFileNeverBreaksTheList() {
        JournalPrefs.Data d = JournalPrefs.sane(new Gson().fromJson("{\"show\":\"NONSENSE\",\"size\":9000,\"top\":-4,\"unpinned\":null}", JournalPrefs.Data.class));
        assertEquals(JournalPrefs.Show.ALWAYS, d.show);
        assertEquals(160, d.size);
        assertEquals(0, d.top);
        assertTrue(d.unpinned.isEmpty());
        assertTrue(d.marks);
        assertNotNull(JournalPrefs.sane(null));
    }
}
