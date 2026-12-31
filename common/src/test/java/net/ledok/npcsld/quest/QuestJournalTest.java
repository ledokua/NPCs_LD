package net.ledok.npcsld.quest;

import io.netty.buffer.Unpooled;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.network.JournalPayloads;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class QuestJournalTest {
    private static final ResourceLocation SOURCE = ResourceLocation.parse("test:quests");
    private static JournalEntry.Category category;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
        category = new JournalEntry.Category("smith", Component.literal("Smith"), new ItemStack(Items.ANVIL));
    }

    private static JournalEntry quest(String id, int done) {
        GlobalPos home = GlobalPos.of(Level.OVERWORLD, new BlockPos(10, 64, -20));
        return JournalEntry.of(ResourceLocation.parse("test:" + id), category, Component.literal(id), JournalEntry.Status.ACTIVE)
                .description(Component.translatable("quest.test.story", "Alex"))
                .giver(Component.literal("Hnat"), new JournalEntry.Place(Optional.of(home), Optional.of(new UUID(1, 2))))
                .target(JournalEntry.Place.at(home))
                .objective(Component.literal("Forge swords"), done, 5, Component.literal("hot metal only"))
                .objective(Component.literal("Talk to Hnat"), 1, 1)
                .reward(new ItemStack(Items.IRON_INGOT, 12)).reward(ItemStack.EMPTY)
                .note(Component.literal("120 coins")).after(List.of(ResourceLocation.parse("test:before"))).mapOnly().build();
    }

    @Test
    void entriesSurviveTheNetwork() {
        JournalPayloads.Entries sent = new JournalPayloads.Entries(SOURCE, Optional.of(List.of(quest("a", 0).id())), List.of(quest("a", 3)));
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(),
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        JournalPayloads.Entries.STREAM_CODEC.encode(buf, sent);
        JournalPayloads.Entries back = JournalPayloads.Entries.STREAM_CODEC.decode(buf);
        assertEquals(0, buf.readableBytes());
        assertEquals(SOURCE, back.source());
        assertEquals(sent.order(), back.order());
        assertTrue(sent.changed().get(0).sameAs(back.changed().get(0)));
        assertEquals(1, back.changed().get(0).rewards().size(), "an empty stack is no reward");
    }

    @Test
    void onlyWhatChangedIsSent() {
        List<JournalEntry> was = List.of(quest("a", 1), quest("b", 1));
        assertNull(QuestJournal.news(SOURCE, was, List.of(quest("a", 1), quest("b", 1))));

        JournalPayloads.Entries counted = QuestJournal.news(SOURCE, was, List.of(quest("a", 1), quest("b", 2)));
        assertNotNull(counted);
        assertEquals(Optional.empty(), counted.order());
        assertEquals(List.of("b"), counted.changed().stream().map(e -> e.id().getPath()).toList());
    }

    @Test
    void theClientEndsUpWithTheServersList() {
        List<JournalEntry> was = List.of();
        for (List<JournalEntry> now : List.of(
                List.of(quest("a", 1), quest("b", 1)),
                List.of(quest("a", 1), quest("b", 4)),
                List.of(quest("b", 4), quest("c", 0), quest("a", 1)),
                List.of(quest("c", 0)),
                List.<JournalEntry>of())) {
            JournalPayloads.Entries news = QuestJournal.news(SOURCE, was, now);
            assertNotNull(news);
            List<JournalEntry> client = QuestJournal.merge(was, news);
            assertEquals(now.size(), client.size());
            for (int i = 0; i < now.size(); i++) assertTrue(now.get(i).sameAs(client.get(i)));
            was = now;
        }
    }
}
