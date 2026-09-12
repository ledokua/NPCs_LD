package net.ledok.npcsld.npc;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogGraph;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.node.DialogNode;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class NpcPresetCodecTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static DialogGraph graph() {
        return DialogGraph.builder().node(DialogNode.of("d", Component.literal("hi"))).entry("d").build();
    }

    @Test
    void roundTripWithDialogs() {
        ResourceLocation id = ResourceLocation.parse("world:test");
        NpcPreset p = new NpcPreset(NpcData.DEFAULT.withDialog(Optional.of(id)), Map.of(id, graph()), Optional.empty());
        JsonElement json = NpcPreset.CODEC.encodeStart(JsonOps.INSTANCE, p).getOrThrow();
        NpcPreset back = NpcPreset.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(1, back.dialogs().size());
        assertNotNull(back.dialogs().get(id));
        assertEquals(Optional.of(id), back.npc().dialog());
    }

}
