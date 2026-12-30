package net.ledok.npcsld.client.quest;

import net.ledok.npcsld.client.npc.NpcBubbles;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.npcsld.quest.JournalEntry;
import net.ledok.vectorlib.client.canvas.TextNode;
import net.ledok.vectorlib.client.canvas.VectorCanvas;
import net.ledok.vectorlib.client.presentation.CanvasOverlay;
import net.ledok.vectorlib.client.presentation.Placement;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * The marks above NPCs: a gold "!" over one who has a quest for this player, a green "?" over one who waits for a
 * finished quest, a grey "?" while it is under way.
 */
public final class QuestMarks {
    /** How often the NPCs in sight are matched against the journal, in client ticks. */
    private static final int EVERY = 5;

    enum Mark {
        READY("?", 0xFF7BE05A), AVAILABLE("!", 0xFFFFCC33), ACTIVE("?", 0xFFB4B4B4);

        final String sign;
        final int color;

        Mark(String sign, int color) {
            this.sign = sign;
            this.color = color;
        }
    }

    private record Shown(Mark mark, Entity entity, CanvasOverlay.Handle handle) {}

    private static final Map<UUID, Shown> SHOWN = new HashMap<>();
    /** NPCs of this level by their ids, refreshed with the marks. */
    private static final Map<UUID, Entity> NEAR = new HashMap<>();
    private static int ticks;

    private QuestMarks() {}

    static @Nullable Entity entity(UUID id) {
        Entity e = NEAR.get(id);
        return e == null || e.isRemoved() ? null : e;
    }

    /** The mark one quest puts on one NPC; the quests' best mark wins, in the order of {@link Mark}. */
    static @Nullable Mark mark(JournalEntry e, UUID npc) {
        return switch (e.status()) {
            case READY -> npc.equals(ClientJournal.npc(e.target().or(e::giverAt).orElse(null)))
                    || e.recipients().stream().anyMatch(r -> npc.equals(ClientJournal.npc(r.at().orElse(null)))) ? Mark.READY : null;
            case AVAILABLE -> npc.equals(ClientJournal.npc(e.giverAt().orElse(null))) ? Mark.AVAILABLE : null;
            case ACTIVE -> npc.equals(ClientJournal.npc(e.giverAt().orElse(null))) ? Mark.ACTIVE : null;
            case LOCKED, COMPLETED, FAILED -> null;
        };
    }

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (++ticks % EVERY != 0) return;
        NEAR.clear();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof NpcEntity) NEAR.put(e.getUUID(), e);
        }
        boolean on = JournalPrefs.get().marks;
        Map<UUID, Mark> want = new HashMap<>();
        if (on && !NEAR.isEmpty()) {
            for (JournalEntry quest : ClientJournal.all()) {
                for (UUID npc : NEAR.keySet()) {
                    Mark m = mark(quest, npc);
                    if (m != null) want.merge(npc, m, (a, b) -> a.ordinal() <= b.ordinal() ? a : b);
                }
            }
        }
        Iterator<Map.Entry<UUID, Shown>> it = SHOWN.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Shown> s = it.next();
            Entity now = NEAR.get(s.getKey());
            if (now != s.getValue().entity() || want.get(s.getKey()) != s.getValue().mark()) {
                s.getValue().handle().hide();
                it.remove();
            }
        }
        want.forEach((npc, m) -> SHOWN.computeIfAbsent(npc, k -> show(NEAR.get(npc), m)));
        // A speech bubble hangs in the same place, and what somebody says goes first.
        SHOWN.values().forEach(s -> s.handle().visible(!NpcBubbles.speaks(s.entity().getId())));
    }

    private static Shown show(Entity npc, Mark mark) {
        VectorCanvas canvas = VectorCanvas.create(20, 28);
        // A dark twin on every side: the sign has to read against sky, leaves and stone alike.
        for (int[] d : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}, {-1, -1}, {1, 1}, {-1, 1}, {1, -1}}) {
            canvas.add(sign(mark, 0xFF1A120A).at(10 + d[0] * 1.6f, 2 + d[1] * 1.6f));
        }
        canvas.add(sign(mark, mark.color).at(10, 2));
        return new Shown(mark, npc, CanvasOverlay.show(canvas, Placement.InWorld.billboard(() -> {
            if (npc.isRemoved()) return null;
            float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
            double sway = Math.sin((npc.tickCount + partial) * 0.1) * 0.04;
            return npc.getPosition(partial).add(0, npc.getBbHeight() + 0.62 + sway, 0);
        }, 0.022f)));
    }

    private static TextNode sign(Mark mark, int color) {
        return TextNode.of(mark.sign).scale(3).align(TextNode.Align.CENTER).color(color);
    }

    static void clear() {
        SHOWN.values().forEach(s -> s.handle().hide());
        SHOWN.clear();
        NEAR.clear();
    }
}
