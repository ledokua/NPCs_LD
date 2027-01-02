package net.ledok.npcsld.quest;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.GraphValidator;
import net.ledok.npcsld.reputation.Reputation;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class QuestTest {
    private static final ResourceLocation A = ResourceLocation.parse("test:a"), B = ResourceLocation.parse("test:b");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static DialogGraph graph(String nodes, String edges) {
        return DialogGraph.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"nodes\":[" + nodes + "],\"edges\":[" + edges + "],\"entries\":[{\"target\":\"s\"}]}")).getOrThrow();
    }

    private static final String START = "{\"type\":\"npcs_ld:quest_start\",\"id\":\"s\",\"quest\":\"q\",\"title\":\"Q\"}";
    private static final String END = "{\"type\":\"npcs_ld:quest_end\",\"id\":\"e\",\"quest\":\"q\",\"needs_ready\":false}";

    private static List<String> problems(DialogGraph g, GraphValidator.Severity severity) {
        return GraphValidator.validate(g).stream().filter(p -> p.severity() == severity).map(GraphValidator.Problem::message).toList();
    }

    private static QuestStage stage(QuestStage.Mode mode, boolean... optional) {
        List<QuestObjective> all = new java.util.ArrayList<>();
        for (boolean o : optional) all.add(QuestObjective.of(new net.ledok.npcsld.dialog.condition.EventCondition("x", 1)).withOptional(o));
        return QuestStage.EMPTY.withObjectives(all).withMode(mode);
    }

    @Test
    void aStepIsDoneByWhatIsNotOptional() {
        QuestStage all = stage(QuestStage.Mode.ALL, false, true, false);
        assertFalse(all.fulfilled(new boolean[] { true, true, false }));
        assertTrue(all.fulfilled(new boolean[] { true, false, true }));
        QuestStage any = stage(QuestStage.Mode.ANY, false, true, false);
        assertFalse(any.fulfilled(new boolean[] { false, true, false }));
        assertTrue(any.fulfilled(new boolean[] { false, false, true }));
        assertTrue(QuestStage.EMPTY.fulfilled(new boolean[0]));
    }

    /** "Any of these" must not take all of these. */
    @Test
    void anyOfThemCostsOne() {
        var bread = QuestObjective.of(new net.ledok.npcsld.dialog.condition.ItemCondition(BuiltInRegistries.ITEM.wrapAsHolder(Items.BREAD), 1));
        var deed = QuestObjective.of(new net.ledok.npcsld.dialog.condition.EventCondition("x", 1));
        QuestStage any = QuestStage.EMPTY.withObjectives(List.of(bread, bread, deed)).withMode(QuestStage.Mode.ANY);
        long[] none = new long[3];
        assertEquals(List.of(0), any.paid(new boolean[] { true, true, false }, none));
        assertEquals(List.of(2), any.paid(new boolean[] { true, true, true }, none), "what costs nothing goes first");
        assertEquals(List.of(0, 1), any.withMode(QuestStage.Mode.ALL).paid(new boolean[] { true, true, false }, none));
    }

    /** "Hand over 8 of these, or carry 2 of those": whoever has both still pays with one of them. */
    @Test
    void oneOfAnyIsPaidEvenWhenAnotherIsAlreadyDone() {
        var item = BuiltInRegistries.ITEM.wrapAsHolder(Items.BREAD);
        var given = QuestObjective.of(new net.ledok.npcsld.dialog.condition.ItemCondition(item, 8)).withHandIn(true);
        var shown = QuestObjective.of(new net.ledok.npcsld.dialog.condition.ItemCondition(item, 2));
        var deed = QuestObjective.of(new net.ledok.npcsld.dialog.condition.EventCondition("x", 1));
        QuestStage any = QuestStage.EMPTY.withObjectives(List.of(given, shown, deed)).withMode(QuestStage.Mode.ANY);
        boolean[] both = { true, true, false }, second = { false, true, false }, all = { true, true, true };
        assertEquals(0, any.whichToGive(both, new long[3], c -> 8), "enough of it: that is what is given");
        assertEquals(List.of(0), any.paid(both, new long[] { 8, 2, 0 }), "and it was all there is to pay");
        assertEquals(-1, any.whichToGive(second, new long[3], c -> 3), "too little of it: nothing is given for nothing");
        assertEquals(List.of(1), any.paid(second, new long[] { 0, 2, 0 }), "and the other one is paid");
        assertEquals(0, any.whichToGive(second, new long[] { 5, 2, 0 }, c -> 3), "what is missing can be given now");
        assertEquals(-1, any.whichToGive(all, new long[3], c -> 8), "a deed costs nothing");
        assertEquals(List.of(2), any.paid(all, new long[] { 0, 2, 1 }));
        assertEquals(List.of(0, 1), any.withMode(QuestStage.Mode.ALL).paid(both, new long[] { 8, 2, 0 }));
    }

    private static String start(String quest, String asks, String state) {
        return "{\"type\":\"npcs_ld:quest_start\",\"id\":\"s_" + quest + "\",\"quest\":\"" + quest + "\",\"title\":\"Q\",\"requires\":[{\"type\":\"npcs_ld:quest\",\"quest\":\"" + asks
                + "\",\"state\":\"" + state + "\"}]}";
    }

    @Test
    void questsThatAskEachOtherForLeaveAreNamed() {
        String circle = "whether it can be taken";
        assertTrue(problems(graph(start("q", "q", "available"), ""), GraphValidator.Severity.ERROR).stream().anyMatch(p -> p.contains(circle)));
        assertTrue(problems(graph(start("q", "r", "locked") + "," + start("r", "q", "available"), ""), GraphValidator.Severity.ERROR).stream().anyMatch(p -> p.contains(circle)));
        assertTrue(problems(graph(start("q", "r", "completed") + "," + start("r", "q", "available"), ""), GraphValidator.Severity.ERROR).stream().noneMatch(p -> p.contains(circle)));
        QuestIndex across = QuestIndex.build(Map.of(A, graph(start("q", "r", "available"), ""), B, graph(start("r", "q", "available"), "")));
        assertTrue(across.problems().stream().anyMatch(p -> p.contains(circle)), across.problems()::toString);
    }

    private static String asks(String quest, String id, int step, String other, String state) {
        return "{\"type\":\"npcs_ld:quest_st" + (step == 1 ? "art\",\"title\":\"Q\"" : "ep\",\"step\":" + step) + ",\"id\":\"" + id + "\",\"quest\":\"" + quest
                + "\",\"objectives\":[{\"condition\":{\"type\":\"npcs_ld:quest\",\"quest\":\"" + other + "\",\"state\":\"" + state + "\"}}]}";
    }

    @Test
    void objectivesThatWaitForEachOtherAreNamed() {
        String circle = "so there is no answer";
        java.util.function.Function<String, Boolean> named = nodes -> problems(graph(nodes, ""), GraphValidator.Severity.ERROR).stream().anyMatch(p -> p.contains(circle));
        assertTrue(named.apply(asks("q", "a", 1, "q", "ready")), "itself");
        assertTrue(named.apply(asks("q", "a", 1, "r", "ready") + "," + asks("r", "b", 1, "q", "ready")), "each other");
        assertTrue(named.apply(asks("q", "a", 1, "r", "completed") + "," + asks("q", "c", 2, "r", "ready") + "," + asks("r", "b", 1, "q", "ready")), "from a later step");
        assertTrue(named.apply(asks("q", "a", 1, "r", "available") + "," + start("r", "q", "ready")), "by way of 'requires'");
        assertFalse(named.apply(asks("q", "a", 1, "r", "ready") + "," + asks("r", "b", 1, "q", "active")), "no circle");
        QuestIndex across = QuestIndex.build(Map.of(A, graph(asks("q", "a", 1, "r", "ready"), ""), B, graph(asks("r", "b", 1, "q", "ready"), "")));
        assertEquals(2, across.problems().stream().filter(p -> p.contains(circle)).count(), across.problems()::toString);
    }

    @Test
    void stepsThatGoRoundWithNothingToDoAreAnError() {
        String two = "{\"type\":\"npcs_ld:quest_step\",\"id\":\"b\",\"quest\":\"q\",\"step\":2,\"back\":true}", three = two.replace("\"b\"", "\"c\"").replace("\"step\":2", "\"step\":3");
        String round = "{\"from\":\"b\",\"from_port\":\"advanced\",\"to\":\"c\"},{\"from\":\"c\",\"from_port\":\"advanced\",\"to\":\"b\"}";
        assertTrue(problems(graph(START + "," + two + "," + three, round), GraphValidator.Severity.ERROR).stream().anyMatch(p -> p.contains("for ever")));
        String busy = three.replace("\"back\":true", "\"back\":true,\"objectives\":[{\"condition\":{\"type\":\"npcs_ld:event\",\"event\":\"x\"}}]");
        assertTrue(problems(graph(START + "," + two + "," + busy, round), GraphValidator.Severity.ERROR).stream().noneMatch(p -> p.contains("for ever")));
    }

    @Test
    void rewardsBehindALineAreWarnedOf() {
        String line = "{\"type\":\"npcs_ld:dialog\",\"id\":\"d\",\"text\":\"Thanks\"}", gift = "{\"type\":\"npcs_ld:action\",\"id\":\"g\",\"actions\":[{\"type\":\"npcs_ld:xp\",\"amount\":5}]}";
        assertTrue(problems(graph(START + "," + END + "," + line + "," + gift, "{\"from\":\"e\",\"to\":\"d\"},{\"from\":\"d\",\"to\":\"g\"}"), GraphValidator.Severity.WARNING)
                .stream().anyMatch(p -> p.contains("give first")));
        assertTrue(problems(graph(START + "," + END + "," + line + "," + gift, "{\"from\":\"e\",\"to\":\"g\"},{\"from\":\"g\",\"to\":\"d\"}"), GraphValidator.Severity.WARNING)
                .stream().noneMatch(p -> p.contains("give first")));
    }

    /** A condition from a mod that is not there costs neither its neighbours nor itself. */
    @Test
    void whatCannotBeReadIsKept() {
        var codec = net.ledok.npcsld.dialog.condition.UnreadableCondition.KEEPING.listOf();
        JsonElement json = JsonParser.parseString("[{\"type\":\"gone:mana\",\"least\":[1,{\"deep\":true}]},{\"type\":\"npcs_ld:flag\",\"key\":\"k\",\"op\":\"is_set\"}]");
        var read = codec.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(2, read.size());
        assertInstanceOf(net.ledok.npcsld.dialog.condition.FlagCondition.class, read.get(1));
        assertTrue(read.get(0).test(null));
        var nbt = codec.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, read).getOrThrow();
        var back = codec.encodeStart(JsonOps.INSTANCE, codec.parse(net.minecraft.nbt.NbtOps.INSTANCE, nbt).getOrThrow()).getOrThrow().getAsJsonArray();
        assertEquals("gone:mana", back.get(0).getAsJsonObject().get("type").getAsString(), "through the save and back");
        assertEquals(json.getAsJsonArray().get(1), back.get(1));
    }

    @Test
    void aBrokenSettingsFileChangesNothing(@org.junit.jupiter.api.io.TempDir java.nio.file.Path config) throws IOException {
        java.nio.file.Path file = config.resolve("npcs_ld/quests.json");
        java.nio.file.Files.createDirectories(file.getParent());
        try {
            java.nio.file.Files.writeString(file, "{\"reputation\": false,,}");
            QuestSettings.setLocalPath(config);
            QuestSettings.reload();
            assertTrue(QuestSettings.problem().isPresent());
            assertFalse(QuestSettings.get().quests(), "nobody knows what was switched off, so nothing moves");
            java.nio.file.Files.writeString(file, "{\"reputation\": false}");
            QuestSettings.reload();
            assertTrue(QuestSettings.problem().isEmpty());
            assertTrue(QuestSettings.get().quests());
            java.nio.file.Files.writeString(file, "{\"reputation\": fal");
            QuestSettings.reload();
            assertTrue(QuestSettings.problem().isPresent());
            assertTrue(QuestSettings.get().quests());
            assertFalse(QuestSettings.get().reputation(), "the settings from before stay");
            QuestSettings.save(QuestSettings.DEFAULT);
            assertTrue(QuestSettings.problem().isEmpty());
            assertEquals("{\"reputation\": fal", java.nio.file.Files.readString(file.resolveSibling("quests.json.broken")));
        } finally {
            QuestSettings.setLocalPath(null);
        }
    }

    @Test
    void longAnswersTravelInParts() {
        String json = "a𝄞".repeat(500);
        var parts = net.ledok.npcsld.network.QuestEditorPayloads.Answer.parts("quests", json, 100);
        assertTrue(parts.get(0).first() && !parts.get(0).last());
        assertTrue(parts.get(parts.size() - 1).last());
        assertEquals(1, parts.stream().filter(p -> p.first()).count());
        assertTrue(parts.stream().noneMatch(p -> p.json().length() > 100 || Character.isHighSurrogate(p.json().charAt(p.json().length() - 1))));
        assertEquals(json, String.join("", parts.stream().map(p -> p.json()).toList()));
        assertEquals(1, net.ledok.npcsld.network.QuestEditorPayloads.Answer.parts("quests", "", 100).size());
    }

    @Test
    void namesDoNotLeadOutOfTheirFolder(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws IOException {
        assertEquals(dir.resolve("town/baker.json").toAbsolutePath().normalize(), net.ledok.npcsld.util.LocalFiles.file(dir, "town/baker"));
        for (String bad : List.of("../server", "a/../../b", "../" + dir.getFileName() + "x/b")) {
            assertThrows(IOException.class, () -> net.ledok.npcsld.util.LocalFiles.file(dir, bad), bad);
        }
    }

    @Test
    void inOrderOpensOneAfterAnother() {
        QuestStage s = stage(QuestStage.Mode.IN_ORDER, false, true, false);
        boolean[] none = new boolean[3], first = { true, false, false };
        assertTrue(s.open(0, none));
        assertFalse(s.open(1, none));
        assertTrue(s.open(1, first));
        assertTrue(s.open(2, first), "an optional one is no gate");
    }

    @Test
    void aQuestIsGatheredFromSeveralDialogs() {
        DialogGraph a = graph(START + ",{\"type\":\"npcs_ld:quest_step\",\"id\":\"t\",\"quest\":\"q\",\"step\":2}", "{\"from\":\"s\",\"from_port\":\"advanced\",\"to\":\"t\"}");
        DialogGraph b = graph(END + ",{\"type\":\"npcs_ld:action\",\"id\":\"r\",\"actions\":[{\"type\":\"npcs_ld:give_item\",\"item\":\"minecraft:bread\",\"count\":3},"
                + "{\"type\":\"npcs_ld:xp\",\"amount\":5}]}", "{\"from\":\"e\",\"to\":\"r\"}");
        QuestIndex index = QuestIndex.build(Map.of(A, a, B, b));
        QuestIndex.Quest q = index.quest("q");
        assertEquals(A, q.startRef().graph());
        assertTrue(q.step(1).advances());
        assertFalse(q.step(2).advances());
        QuestIndex.End end = q.ending("e");
        assertEquals(2, end.from(), "an ending belongs to the last step unless it says otherwise");
        assertEquals(3, end.rewards().items().get(0).getCount());
        assertEquals(1, end.rewards().notes().size());
        assertTrue(index.problems().isEmpty(), () -> index.problems().toString());
        assertFalse(QuestIndex.build(Map.of(B, b)).problems().isEmpty(), "nothing starts it");
        assertFalse(QuestIndex.build(Map.of(A, a)).problems().isEmpty(), "nothing ends it");
    }

    /** After an edit each objective finds what was counted for it, and a new one finds nothing. */
    @Test
    void countsFollowTheirObjective() {
        PlayerQuests.Progress p = new PlayerQuests.Progress();
        p.arm(1, List.of(10, 20, 20));
        p.counts[0] = 3; p.met[0] = true;
        p.counts[1] = 1;
        p.counts[2] = 2;
        assertFalse(p.fit(List.of(10, 20, 20)), "nothing changed");
        assertTrue(p.fit(List.of(20, 30, 10, 20)));
        assertArrayEquals(new long[] { 1, 0, 3, 2 }, p.counts, "two that ask for the same are two");
        assertArrayEquals(new boolean[] { false, false, true, false }, p.met);
        assertTrue(p.fit(List.of()));
        assertEquals(0, p.counts.length);
    }

    /** How much is wanted is no part of what is asked for; what is wanted is. */
    @Test
    void anAmountIsNoOtherObjective() {
        List<Integer> asks = new java.util.ArrayList<>();
        for (String c : List.of("\"event\":\"a\",\"amount\":2", "\"event\":\"a\",\"amount\":5", "\"event\":\"b\",\"amount\":2")) {
            DialogGraph g = graph("{\"type\":\"npcs_ld:quest_start\",\"id\":\"s\",\"quest\":\"q\",\"title\":\"Q\",\"objectives\":[{\"condition\":{\"type\":\"npcs_ld:event\"," + c + "}}]}", "");
            asks.addAll(QuestIndex.build(Map.of(A, g)).quest("q").step(1).asks());
        }
        assertEquals(asks.get(0), asks.get(1));
        assertNotEquals(asks.get(0), asks.get(2));
    }

    /** Half a step is no step: what it asked for could be what is missing. */
    @Test
    void aStepReadInPartIsNotWhole() {
        String gap = "{\"nodes\":[{\"type\":\"npcs_ld:quest_start\",\"id\":\"s\",\"quest\":\"q\",\"objectives\":[{\"condition\":{\"type\":\"npcs_ld:item\",\"item\":\"gone:coin\"}}]}],\"entries\":[]}";
        DialogGraph g = DialogGraph.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(gap)).resultOrPartial(e -> {}).orElseThrow();
        assertFalse(QuestIndex.build(Map.of(A, g)).quest("q").step(1).whole());
        assertTrue(QuestIndex.build(Map.of(A, graph(START, ""))).quest("q").step(1).whole());
    }

    @Test
    void gatesInACircleAreAnError() {
        String gates = "{\"type\":\"npcs_ld:gate\",\"id\":\"g1\",\"mode\":\"and\"},{\"type\":\"npcs_ld:gate\",\"id\":\"g2\",\"mode\":\"and\"}";
        String one = "{\"from\":\"g1\",\"from_port\":\"value\",\"to\":\"g2\",\"to_port\":\"inputs\"}", back = "{\"from\":\"g2\",\"from_port\":\"value\",\"to\":\"g1\",\"to_port\":\"inputs\"}";
        assertTrue(problems(graph(START + "," + gates, one + "," + back), GraphValidator.Severity.ERROR).stream().anyMatch(m -> m.contains("waits for its own value")));
        assertTrue(problems(graph(START + "," + gates, one), GraphValidator.Severity.ERROR).stream().noneMatch(m -> m.contains("waits for its own value")));
    }

    @Test
    void closingWorksBothWays() {
        String one = START.replace("\"title\"", "\"closes\":[\"other\"],\"title\"");
        QuestIndex index = QuestIndex.build(Map.of(A, graph(one + "," + END, "")));
        assertTrue(index.closedBy("q").contains("other"));
        assertTrue(index.closedBy("other").contains("q"));
    }

    @Test
    void aQuestThatWaitsForItselfIsNamed() {
        QuestIndex index = QuestIndex.build(Map.of(A, graph(START.replace("\"title\"", "\"after\":[\"r\"],\"title\"") + "," + END, ""),
                B, graph((START + "," + END).replace("\"q\"", "\"r\"").replace("\"title\"", "\"after\":[\"q\"],\"title\""), "")));
        assertTrue(index.comesAfter("q", "r"));
        assertTrue(index.problems().stream().anyMatch(p -> p.contains("comes after itself")), () -> index.problems().toString());
    }

    @Test
    void theValidatorNamesWhatCannotWork() {
        assertTrue(problems(graph(START.replace("\"q\"", "\"Bad Id\""), ""), GraphValidator.Severity.ERROR).get(0).contains("bad quest id"));
        String talk = START.replace("\"title\"", "\"objectives\":[{\"condition\":{\"type\":\"npcs_ld:talked_again\"}}],\"title\"");
        assertTrue(problems(graph(talk, ""), GraphValidator.Severity.ERROR).get(0).contains("during a conversation"));
        String nowhere = START.replace("\"title\"", "\"target\":{\"radius\":3},\"title\"");
        assertTrue(problems(graph(nowhere, ""), GraphValidator.Severity.ERROR).get(0).contains("points nowhere"));
        String wordless = START.replace("\"title\"", "\"objectives\":[{\"condition\":{\"type\":\"npcs_ld:event\",\"event\":\"x\"}}],\"title\"");
        assertTrue(problems(graph(wordless, ""), GraphValidator.Severity.WARNING).get(0).contains("no text"));
        assertTrue(problems(graph(START, ""), GraphValidator.Severity.ERROR).isEmpty());
    }

    @Test
    void rivalsTakeOffenceAndFriendsShare() {
        Reputation.Tie rival = new Reputation.Tie(A, -0.5f), friend = new Reputation.Tie(A, 0.5f);
        assertEquals(-10, rival.of(20));
        assertEquals(0, rival.of(-20), "a rival is not pleased by a loss");
        assertEquals(10, friend.of(20));
        assertEquals(-10, friend.of(-20));
    }

    @Test
    void levelsAreFoundByPoints() {
        Reputation r = Reputation.titled(Component.literal("R"));
        assertEquals("neutral", r.levels().get(r.levelIndex(0)).id());
        assertEquals("known", r.levels().get(r.levelIndex(150)).id());
        assertEquals("hostile", r.levels().get(r.levelIndex(-5000)).id());
        JsonElement json = Reputation.CODEC.encodeStart(JsonOps.INSTANCE, r.withLevels(r.levels().subList(0, 2))).getOrThrow();
        assertEquals(2, Reputation.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().levels().size());
    }

    @Test
    void settingsLeftOutKeepTheirUsualValue() {
        QuestSettings s = QuestSettings.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"rules\":{\"ties\":false}}")).getOrThrow();
        assertFalse(s.rules().ties());
        assertTrue(s.rules().repeats() && s.quests() && s.shown().notices());
        assertEquals(QuestSettings.DEFAULT, QuestSettings.CODEC.parse(JsonOps.INSTANCE, QuestSettings.full(QuestSettings.DEFAULT)).getOrThrow());
    }

    @Test
    void whomToHandItToTravelsToTheClient() {
        JournalEntry e = JournalEntry.of(A, new JournalEntry.Category("c", Component.literal("C"), ItemStack.EMPTY), Component.literal("Q"), JournalEntry.Status.READY)
                .recipient(new JournalEntry.Recipient(Component.literal("Smith"), Optional.of(new JournalEntry.Place(Optional.empty(), Optional.of(new UUID(1, 2)))),
                        List.of(new JournalEntry.Effect(Component.literal("Mayor"), false, 0)), List.of(new ItemStack(Items.BREAD, 2)), List.of(Component.literal("5"))))
                .endsAt(1200).build();
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        JournalEntry.STREAM_CODEC.encode(buf, e);
        JournalEntry back = JournalEntry.STREAM_CODEC.decode(buf);
        assertTrue(e.sameAs(back));
        assertFalse(back.recipients().get(0).effects().get(0).up());
        assertEquals(200, back.left(1000));
    }

    @Test
    void theBundledTemplatesAreClean() throws IOException {
        for (String name : List.of("1_bring_items", "2_hunt", "3_other_recipient", "4_raid", "5_contract")) {
            try (InputStream in = QuestTest.class.getResourceAsStream("/data/npcs_ld/quest_templates/" + name + ".json")) {
                assertNotNull(in, name);
                QuestTemplates.Template t = QuestTemplates.Template.CODEC.parse(JsonOps.INSTANCE,
                        JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))).getOrThrow();
                assertTrue(GraphValidator.validate(t.graph()).isEmpty(), name + ": " + GraphValidator.validate(t.graph()));
                assertNotNull(QuestIndex.build(Map.of(A, t.graph())).quest(t.quest()), name);
            }
        }
    }
}
