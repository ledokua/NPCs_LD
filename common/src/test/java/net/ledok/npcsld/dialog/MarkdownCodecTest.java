package net.ledok.npcsld.dialog;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.action.MessageAction;
import net.ledok.npcsld.dialog.node.ActionNode;
import net.ledok.npcsld.dialog.node.BubbleNode;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.ledok.npcsld.dialog.node.OptionNode;
import net.ledok.npcsld.dialog.node.WaitForNode;
import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.npcsld.npc.NpcData;
import net.ledok.npcsld.util.Codecs;
import net.ledok.vectorlib.text.MarkdownText;
import net.ledok.vectorlib.text.TextSize;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.Style;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Authored text fields are Markdown strings, JSON objects for the rest; every round trip is byte-stable. */
class MarkdownCodecTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static JsonElement encode(Component c) {
        return Codecs.TEXT.encodeStart(JsonOps.INSTANCE, c).getOrThrow();
    }

    private static Component decode(JsonElement json) {
        return Codecs.TEXT.parse(JsonOps.INSTANCE, json).getOrThrow();
    }

    /** Per char: the char and its effective style — what a text looks like, whatever its tree. */
    private static List<Map.Entry<Character, Style>> look(Component c) {
        List<Map.Entry<Character, Style>> out = new ArrayList<>();
        c.visit((style, str) -> {
            for (char ch : str.toCharArray()) out.add(Map.entry(ch, style));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    @Test
    void fieldValuesRoundTrip() {
        // input JSON → the JSON it is written back as
        String[][] table = {
                { "\"Hi there\"", "\"Hi there\"" },
                { "\"{#FF8800}**Bram**{/}\"", "\"{#ff8800}**Bram**{/}\"" },
                { "\"***a** b* __u__ ~~s~~ ||o||\"", "\"***a** b* __u__ ~~s~~ ||o||\"" },
                { "\"# {size:1.50}Title{/}\\n-# small print\"", "\"# {size:1.5}Title{/}\\n-# small print\"" },
                { "\"\\\\{player} costs 5\\\\*3\"", "\"\\\\{player} costs 5\\\\*3\"" },
                { "\"{player}, {t:a.b} and {item:#minecraft:logs|x12}\"", "\"{player}, {t:a.b} and {item:#minecraft:logs|x12}\"" },
                { "{\"text\":\"**x**\"}", "\"\\\\*\\\\*x\\\\*\\\\*\"" },
                { "[\"**a**\",\"b\"]", "\"\\\\*\\\\*a\\\\*\\\\*b\"" },
                { "{\"text\":\"Bram\",\"color\":\"gold\",\"bold\":true}", "\"{#ffaa00}**Bram**{/}\"" },
                { "{\"text\":\"\"}", "\"\"" },
        };
        for (String[] row : table) {
            Component first = decode(JsonParser.parseString(row[0]));
            JsonElement once = encode(first);
            assertEquals(JsonParser.parseString(row[1]), once, () -> row[0] + " is written as " + once);
            Component second = decode(once);
            assertEquals(look(first), look(second), () -> row[0] + " looks different after a round trip");
            assertEquals(once, encode(second), () -> row[0] + " is not byte-stable");
            assertEquals(second, decode(encode(second)));
        }
    }

    @Test
    void inexpressibleTextsStayObjects() {
        for (String json : List.of(
                "{\"translate\":\"chat.type.text\",\"with\":[\"a\",\"**b**\"]}",
                "{\"text\":\"click\",\"clickEvent\":{\"action\":\"run_command\",\"value\":\"/help\"}}",
                "{\"text\":\"font\",\"font\":\"minecraft:uniform\"}",
                "{\"text\":\"shift\",\"insertion\":\"inserted\"}",
                "{\"keybind\":\"key.inventory\"}")) {
            Component first = decode(JsonParser.parseString(json));
            JsonElement once = encode(first);
            assertTrue(once.isJsonObject(), () -> json + " should stay an object, was " + once);
            assertEquals(first, decode(once));
            assertEquals(once, encode(decode(once)));
        }
        // "with" strings are plain literals inside an object, never Markdown.
        Component translated = decode(JsonParser.parseString("{\"translate\":\"chat.type.text\",\"with\":[\"a\",\"**b**\"]}"));
        Object arg = ((net.minecraft.network.chat.contents.TranslatableContents) translated.getContents()).getArgs()[1];
        assertEquals("**b**", arg instanceof Component c ? c.getString() : String.valueOf(arg));
    }

    @Test
    void aStringAlwaysDecodesAsMarkdown() {
        assertEquals(JsonParser.parseString("\"x\""), encode(Component.literal("x")));
        assertEquals(MarkdownText.parse("**x**"), decode(new JsonPrimitive("**x**")));
        assertEquals(Component.literal("**x**"), decode(JsonParser.parseString("{\"text\":\"**x**\"}")));
    }

    @Test
    void malformedValuesAreCleanErrors() {
        assertTrue(Codecs.TEXT.parse(JsonOps.INSTANCE, new JsonPrimitive(5)).isError());
        assertTrue(Codecs.TEXT.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"color\":\"gold\"}")).isError());
        assertDoesNotThrow(() -> Codecs.TEXT.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"text\":1,\"clickEvent\":7}")));
    }

    private static final String GRAPH = """
            {
              "title": "Markdown",
              "nodes": [
                { "type": "npcs_ld:dialog", "id": "line", "text": "# {size:1.5}**Bram**{/}\\n-# {#FF8800}the farmer{/}", "speaker": "{#ffaa00}Bram{/}" },
                { "type": "npcs_ld:option", "id": "opt", "text": { "translate": "npcs_ld.option.yes", "with": ["x"] } },
                { "type": "npcs_ld:bubble", "id": "bub", "text": { "text": "**x**" } },
                { "type": "npcs_ld:action", "id": "act", "actions": [ { "type": "npcs_ld:message", "text": ["**a**", "b"], "display": "title" } ] },
                { "type": "npcs_ld:wait_for", "id": "wait", "show_progress": true, "progress_label": "**Zombies** slain" },
                { "type": "npcs_ld:dialog", "id": "esc", "text": "\\\\{player} *and* {player}",
                  "speaker": { "text": "Link", "clickEvent": { "action": "open_url", "value": "https://example.com" } } }
              ],
              "edges": [ { "from": "line", "from_port": "options", "to": "opt" } ],
              "entries": [ { "target": "line" } ]
            }
            """;

    @Test
    void aDialogFileRoundTripsByteStable() {
        DialogGraph first = DialogManager.fromJson(GRAPH);
        String once = DialogManager.toJson(first);
        DialogGraph second = DialogManager.fromJson(once);
        String twice = DialogManager.toJson(second);
        assertEquals(once, twice, "second encode must equal first");

        JsonObject nodes = new JsonObject();
        JsonParser.parseString(once).getAsJsonObject().getAsJsonArray("nodes")
                .forEach(n -> nodes.add(n.getAsJsonObject().get("id").getAsString(), n));
        assertEquals("# {size:1.5}**Bram**{/}\n-# {#ff8800}the farmer{/}", nodes.getAsJsonObject("line").get("text").getAsString());
        assertEquals("{#ffaa00}Bram{/}", nodes.getAsJsonObject("line").get("speaker").getAsString());
        assertTrue(nodes.getAsJsonObject("opt").get("text").isJsonObject(), "a translatable with arguments stays JSON");
        assertEquals("\\*\\*x\\*\\*", nodes.getAsJsonObject("bub").get("text").getAsString());
        assertEquals("\\*\\*a\\*\\*b", nodes.getAsJsonObject("act").getAsJsonArray("actions").get(0).getAsJsonObject().get("text").getAsString());
        assertEquals("**Zombies** slain", nodes.getAsJsonObject("wait").get("progress_label").getAsString());
        assertEquals("\\{player} *and* {player}", nodes.getAsJsonObject("esc").get("text").getAsString());
        assertTrue(nodes.getAsJsonObject("esc").get("speaker").isJsonObject());

        for (String id : List.of("line", "esc")) {
            assertEquals(((DialogNode) first.node(id)).text(), ((DialogNode) second.node(id)).text());
            assertEquals(((DialogNode) first.node(id)).speaker(), ((DialogNode) second.node(id)).speaker());
        }
        assertEquals(((OptionNode) first.node("opt")).text(), ((OptionNode) second.node("opt")).text());
        assertEquals(look(((BubbleNode) first.node("bub")).text()), look(((BubbleNode) second.node("bub")).text()));
        MessageAction m1 = (MessageAction) ((ActionNode) first.node("act")).actions().get(0);
        MessageAction m2 = (MessageAction) ((ActionNode) second.node("act")).actions().get(0);
        assertEquals(look(m1.text()), look(m2.text()));
        assertEquals(MessageAction.Display.TITLE, m2.display());
        WaitForNode wait = (WaitForNode) second.node("wait");
        assertSame(wait.progressLabelText(), wait.progressLabelText(), "the label is parsed once");
        assertEquals("Zombies slain", wait.progressLabelText().getString());
        assertTrue(TextSize.of(((DialogNode) second.node("line")).text().getSiblings().get(0).getStyle()).isPresent());
    }

    @Test
    void npcNamesInNbt() {
        NpcData markdown = NpcData.DEFAULT.withName(MarkdownText.parse("{#ffaa00}**Bram**{/}"));
        Tag tag = NpcData.CODEC.encodeStart(NbtOps.INSTANCE, markdown).getOrThrow();
        Tag name = ((CompoundTag) tag).get("name");
        assertEquals(StringTag.valueOf("{#ffaa00}**Bram**{/}"), name);
        assertEquals(markdown.name(), NpcData.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow().name());

        NpcData translated = NpcData.DEFAULT.withName(Component.translatable("npcs_ld.option.yes"));
        Tag tag2 = NpcData.CODEC.encodeStart(NbtOps.INSTANCE, translated).getOrThrow();
        assertInstanceOf(CompoundTag.class, ((CompoundTag) tag2).get("name"));
        assertEquals(translated.name(), NpcData.CODEC.parse(NbtOps.INSTANCE, tag2).getOrThrow().name());
        assertEquals(tag2, NpcData.CODEC.encodeStart(NbtOps.INSTANCE, NpcData.CODEC.parse(NbtOps.INSTANCE, tag2).getOrThrow()).getOrThrow());

        Tag defaults = NpcData.CODEC.encodeStart(NbtOps.INSTANCE, NpcData.DEFAULT).getOrThrow();
        assertFalse(((CompoundTag) defaults).contains("name"), "parse(\"NPC\") equals the default, so it is still omitted");
    }

    @Test
    void theWireKeepsSizeCarriers() {
        RegistryAccess registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        Component heading = MarkdownText.parse("# {size:1.5}Title{/}");
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        ComponentSerialization.STREAM_CODEC.encode(buf, heading);
        Component back = ComponentSerialization.STREAM_CODEC.decode(buf);
        assertEquals(Optional.of(new TextSize.Size(TextSize.Heading.H1, "1.5")), TextSize.of(back.getSiblings().get(0).getStyle()));

        DialogPayloads.NpcMessage sent = new DialogPayloads.NpcMessage(heading, MessageAction.Display.ACTIONBAR);
        RegistryFriendlyByteBuf buf2 = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        DialogPayloads.NpcMessage.STREAM_CODEC.encode(buf2, sent);
        DialogPayloads.NpcMessage received = DialogPayloads.NpcMessage.STREAM_CODEC.decode(buf2);
        assertEquals(0, buf2.readableBytes());
        assertEquals(sent, received);
    }
}
