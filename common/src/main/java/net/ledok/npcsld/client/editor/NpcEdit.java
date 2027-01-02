package net.ledok.npcsld.client.editor;

import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.EditorPayloads;
import net.ledok.npcsld.npc.NpcData;
import net.ledok.npcsld.npc.NpcEntity;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * An NPC's data while a panel changes it. The server replaces all of it with what is sent, so a change has to start from
 * what the NPC is like now: another editor or a dialog's action may have changed it since the panel opened.
 */
final class NpcEdit {
    /** After so long without the NPC showing it, a change was refused or replaced. */
    private static final long LOST = 5000;

    private final Supplier<NpcData> npc;
    private final Consumer<String> server;
    private final LongSupplier clock;
    /** The last change, as long as the NPC doesn't show it yet: the next one must not take it back. */
    private @Nullable NpcData mine;
    private String sent = "";
    /** What the NPC can be like until then: as it was, and my changes before the last. Anything else is newer. */
    private final Set<String> before = new HashSet<>();
    private long sentAt;

    NpcEdit(NpcEntity npc) {
        this(npc::data, json -> DialogNetwork.INSTANCE.sendToServer(new EditorPayloads.UpdateNpc(npc.getId(), json)), System::currentTimeMillis);
    }

    NpcEdit(Supplier<NpcData> npc, Consumer<String> server, LongSupplier clock) {
        this.npc = npc;
        this.server = server;
        this.clock = clock;
    }

    /** What to change from. */
    NpcData now() {
        NpcData is = npc.get();
        if (mine != null && (clock.getAsLong() - sentAt >= LOST || !before.contains(json(is)))) mine = null;
        return mine != null ? mine : is;
    }

    void send(NpcData next) {
        String json = json(next);
        if (json == null) return;
        now();
        if (mine == null) {
            before.clear();
            before.add(json(npc.get()));
        } else before.add(sent);
        mine = next;
        sent = json;
        sentAt = clock.getAsLong();
        server.accept(json);
    }

    private static @Nullable String json(NpcData data) {
        return NpcData.CODEC.encodeStart(DialogManager.ops(), data).result().map(DialogManager.GSON::toJson).orElse(null);
    }
}
