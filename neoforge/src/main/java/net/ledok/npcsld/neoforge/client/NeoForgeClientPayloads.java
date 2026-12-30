package net.ledok.npcsld.neoforge.client;

import net.ledok.npcsld.client.ClientDialogState;
import net.ledok.npcsld.client.editor.GraphEditorScreen;
import net.ledok.npcsld.client.npc.NpcBubbles;
import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.npcsld.network.EditorPayloads;

/** Client-bound payload handlers; only ever loaded on the physical client (see {@code NpcsLdNeoForge}). */
public final class NeoForgeClientPayloads {
    private NeoForgeClientPayloads() {}

    public static void update(DialogPayloads.Update p) { ClientDialogState.handleUpdate(p); }
    public static void close(DialogPayloads.Close p) { ClientDialogState.handleClose(p); }
    public static void bubble(DialogPayloads.NpcBubble p) { NpcBubbles.show(p); }
    public static void message(DialogPayloads.NpcMessage p) { net.ledok.npcsld.client.dialog.ClientMessages.show(p); }
    public static void open(EditorPayloads.Open p) { GraphEditorScreen.open(p); }
    public static void saveResult(EditorPayloads.SaveResult p) { GraphEditorScreen.onSaveResult(p); }
    public static void dialogList(EditorPayloads.DialogList p) { GraphEditorScreen.onDialogList(p); }
    public static void langTable(EditorPayloads.LangTable p) { net.ledok.npcsld.client.editor.LangKeys.onTable(p); }
    public static void closeScreen(DialogPayloads.CloseScreen p) { ClientDialogState.handleCloseScreen(); }
    public static void watchCondition(DialogPayloads.WatchCondition p) { net.ledok.npcsld.client.watch.ClientWatches.handle(p); }
    public static void journal(net.ledok.npcsld.network.JournalPayloads.Entries p) { net.ledok.npcsld.client.quest.ClientJournal.handle(p); }
    public static void openJournal(net.ledok.npcsld.network.JournalPayloads.Open p) { net.ledok.npcsld.client.quest.JournalKeys.open(); }
    public static void questNotice(net.ledok.npcsld.network.JournalPayloads.Notice p) { net.ledok.npcsld.client.quest.QuestNotices.handle(p); }
    public static void standings(net.ledok.npcsld.network.ReputationPayloads.Standings p) { net.ledok.npcsld.client.quest.ClientStandings.handle(p); }
    public static void questEditor(net.ledok.npcsld.network.QuestEditorPayloads.Answer p) { net.ledok.npcsld.client.editor.QuestLibrary.handle(p); }
    public static void waitProgress(DialogPayloads.WaitProgress p) { ClientDialogState.handleWaitProgress(p); }
}
