package net.ledok.npcsld.client;

import net.ledok.npcsld.client.dialog.DialogPlacements;
import net.ledok.npcsld.client.dialog.DialogPresentation;
import net.ledok.npcsld.client.dialog.DialogStyle;
import net.ledok.npcsld.client.dialog.DialogStyles;
import net.ledok.npcsld.network.DialogNetwork;
import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.vectorlib.client.presentation.CanvasOverlay;
import net.ledok.vectorlib.client.presentation.OverlayInputHandler;
import net.ledok.vectorlib.client.presentation.Placement;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The client's copy of the active dialog and the switch between the two presentation flows.
 * <p>
 * Which one a line gets follows its <em>presentation</em>, not whether it has options: {@code screen} and
 * {@code world_anchored} hold the player still in a {@link DialogScreen}, while {@code in_world} is a
 * non-blocking overlay the player walks around and answers by clicking the billboard.
 */
public final class ClientDialogState {
    /** GLFW keys the in-world overlay claims. Space is deliberately absent: it is the jump key. */
    private static final int KEY_ESCAPE = 256, KEY_ENTER = 257, KEY_NUMPAD_ENTER = 335;

    /** Blocks from the NPC at which a walk-around conversation gives up and closes itself. */
    private static final double LEASH = 32;

    private static @Nullable DialogPayloads.Update current;
    private static @Nullable DialogPresentation presentation;
    private static @Nullable CanvasOverlay.Handle overlay;
    /** The current line's spotlight on a screen part, if it names one. */
    private static net.ledok.vectorlib.client.presentation.Spotlight.@Nullable Handle spotlight;
    /** The current line is pinned: a HUD overlay that never takes input, never leashes, and outlives foreign screens. */
    private static boolean pinned;
    /** One shot per line, so a self-continuing timer cannot fire twice and skip one. */
    private static boolean autoContinued;
    /** True while we are swapping our own screen on purpose, so its teardown is not read as "player left". */
    private static boolean swappingScreen;
    /** Something else took our screen; whether that ended the conversation is decided a frame later. */
    private static boolean screenLost;
    /** The level the conversation belongs to; nothing else notices when the player leaves a world. */
    private static @Nullable net.minecraft.client.multiplayer.ClientLevel dialogLevel;
    /** The player pressed Esc and has not returned to the game yet — pause menu or anything reached from it. */
    private static boolean inPauseChain;
    /** The pinned panel is tucked away by {@link NpcsLdKeys#TOGGLE_PINNED} until toggled back or a new line arrives. */
    private static boolean hiddenByPlayer;

    private ClientDialogState() {}

    public static @Nullable DialogPayloads.Update current() { return current; }

    // ---------------------------------------------------------------- history

    /** One past line (or the player's own picked option) for the history panel. */
    public record HistoryLine(net.minecraft.network.chat.Component speaker,
                              net.minecraft.network.chat.Component text) {}

    private static final int HISTORY_MAX = 100;
    private static final java.util.ArrayDeque<HistoryLine> history = new java.util.ArrayDeque<>();
    /** viewId of the last line recorded, so a re-sent view is not logged twice. */
    private static int lastHistoryViewId = -1;
    /** Bumped whenever the history changes, so the log rebuilds its text nodes only then. */
    private static int historyVersion;

    /** Changes whenever a line is added to or the history is cleared. */
    public static int historyVersion() { return historyVersion; }

    /** Past lines of the current conversation, oldest first. */
    public static java.util.List<HistoryLine> history() { return java.util.List.copyOf(history); }

    private static void pushHistory(net.minecraft.network.chat.Component speaker,
                                    net.minecraft.network.chat.Component text) {
        history.addLast(new HistoryLine(speaker, text));
        historyVersion++;
        while (history.size() > HISTORY_MAX) history.removeFirst();
    }

    public static void handleUpdate(DialogPayloads.Update payload) {
        if (current == null || current.sessionId() != payload.sessionId()) {
            history.clear();
            lastHistoryViewId = -1;
            historyVersion++;
        }
        current = payload;
        autoContinued = false;
        hiddenByPlayer = false; // a new line always shows itself — quest text must not arrive invisibly
        // A new line means the server left whatever wait a client watch belonged to.
        net.ledok.npcsld.client.watch.ClientWatches.clear(payload.sessionId());
        DialogStyle style = DialogStyles.get().resolve(payload.view().style().orElse(null));
        // Node-level presentation override (screen / world_anchored / in_world).
        DialogStyle finalStyle = payload.view().presentation().flatMap(DialogStyle.PlacementMode::parse)
                .map(m -> style.withPlacement(style.placement().withMode(m))).orElse(style);
        // {key:...} placeholders resolve against this client's own bindings, so at display time; items take the
        // style's light level, for when the line is drawn in the world.
        // {npc_head} is this conversation's NPC, taken now and carried in the text, so the history keeps its face.
        DialogPayloads.DialogView view = net.ledok.npcsld.client.watch.ClientKeyText.apply(payload.view(),
                finalStyle.placement().itemLight(), npcFace(payload.npcEntityId()));
        if (payload.viewId() != lastHistoryViewId && !view.text().getString().isEmpty()) {
            lastHistoryViewId = payload.viewId();
            pushHistory(view.speaker(), view.text());
        }
        presentation = new DialogPresentation(finalStyle, view);
        Placement placement = DialogPlacements.of(finalStyle.placement(), payload.npcEntityId());
        showSpotlight(view.highlight());

        Minecraft mc = Minecraft.getInstance();
        dialogLevel = mc.level;
        // Test the resolved placement rather than the style's mode: DialogPlacements quietly downgrades
        // world_anchored and in_world to a screen placement when there is no NPC to hang them on (a dialog
        // opened by command), and such a line must lock like a screen one — as an overlay it would be
        // hit-tested against the crosshair and be permanently unclickable. Pinned is the exception: it is
        // a screen placement on purpose and never wants input, so it stays an overlay with or without NPC.
        pinned = finalStyle.placement().mode() == DialogStyle.PlacementMode.PINNED;
        boolean blocking = !pinned && !(placement instanceof Placement.InWorld);
        hideOverlay();
        if (blocking) {
            if (mc.screen instanceof DialogScreen screen) {
                screen.set(presentation, placement);
                return;
            }
            if (!beforeRespawn(mc.screen)) {
                keepTypedChat(mc.screen);
                closeContainer(mc);
            }
            if (beforeRespawn(mc.screen)) {
                // Popping the death screen to show a line would be worse than ending the conversation,
                // and leaving the line unshown would strand the session on the server.
                requestClose();
            } else {
                mc.setScreen(new DialogScreen(presentation, placement));
            }
        } else {
            if (mc.screen instanceof DialogScreen) swapScreen(mc, null);
            // A pinned overlay claims no keys and no clicks: the player is free, and only auto-continue
            // or the server's wait_for moves the conversation on. It also keeps drawing above any screen
            // the player (or an action) opens — quest book, crafting table — via the SCREEN render stage.
            // The pause menu is the exception: Esc means "step away from the game", so there the overlay
            // drops to the HUD layer and dims underneath like the hotbar.
            overlay = CanvasOverlay.show(presentation.canvas(), placement, pinned ? null : new InWorldInput());
            if (pinned) overlay.overScreens(ClientDialogState::drawsOverScreen);
            lastUiHeight = mc.getWindow().getGuiScaledHeight();
        }
    }

    /** The death screen, or the end credits: only these ask the server for the respawn, so nothing may replace them. */
    private static boolean beforeRespawn(@Nullable net.minecraft.client.gui.screens.Screen screen) {
        return screen instanceof net.minecraft.client.gui.screens.DeathScreen || screen instanceof net.minecraft.client.gui.screens.WinScreen;
    }

    /**
     * Close an open container as Esc would: replacing its screen alone leaves it open on the server, with the item on the
     * cursor in it. The server answers nothing to this, so it can't take the dialog down afterwards.
     */
    private static void closeContainer(Minecraft mc) {
        var player = mc.player;
        if (player == null) return;
        if (player.containerMenu != player.inventoryMenu
                || mc.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) player.closeContainer();
    }

    /** A message that was being typed can be had back with the Up key in the chat, as if it had been sent. */
    private static void keepTypedChat(@Nullable net.minecraft.client.gui.screens.Screen screen) {
        if (!(screen instanceof net.minecraft.client.gui.screens.ChatScreen)) return;
        for (var child : screen.children()) {
            if (!(child instanceof net.minecraft.client.gui.components.EditBox box)) continue;
            String typed = box.getValue().trim();
            if (!typed.isEmpty()) Minecraft.getInstance().gui.getChat().addRecentChat(typed);
            return;
        }
    }

    /** GUI-scaled window height the current overlay's placement was derived from (see {@link #tickOverlay}). */
    private static int lastUiHeight;

    /** The hide/show keybind. Pinned lines only: every other presentation needs its input or its screen. */
    private static void togglePinnedHidden() {
        if (!pinned || current == null || presentation == null) return;
        hiddenByPlayer = !hiddenByPlayer;
        if (hiddenByPlayer) hideOverlay();
        else rebuildOverlay();
        // Tucking the panel away hides the part it points at too: the two belong together.
        showSpotlight(hiddenByPlayer ? java.util.Optional.empty() : current.view().highlight());
    }

    /** (Re)build the overlay from the current presentation — after unhiding, or a GUI-scale change. */
    private static void rebuildOverlay() {
        DialogPresentation p = presentation;
        if (p == null || current == null) return;
        hideOverlay();
        overlay = CanvasOverlay.show(p.canvas(), DialogPlacements.of(p.style().placement(), current.npcEntityId()),
                pinned ? null : new InWorldInput());
        if (pinned) overlay.overScreens(ClientDialogState::drawsOverScreen);
        lastUiHeight = Minecraft.getInstance().getWindow().getGuiScaledHeight();
    }

    /**
     * Whether a pinned overlay stays above the given screen. Not just {@code !(s instanceof PauseScreen)}:
     * clicking Options replaces the pause menu with screens we cannot tell from a quest book by class, so
     * the first sight of the pause menu latches "the player stepped away" and the overlay stays underneath
     * everything Esc leads to — settings, controls, resource packs — until {@link #tickOverlay} sees the
     * player back in the game with no screen open.
     */
    private static boolean drawsOverScreen(net.minecraft.client.gui.screens.Screen s) {
        if (s instanceof net.minecraft.client.gui.screens.PauseScreen) inPauseChain = true;
        return !inPauseChain;
    }

    /**
     * GUI-space rectangle {@code [x, y, w, h]} of the pinned overlay, or null when none is showing.
     * For item-browser mods (EMI) to keep their panels from underneath it.
     */
    public static int @Nullable [] pinnedScreenBounds() {
        DialogPresentation p = presentation;
        CanvasOverlay.Handle h = overlay;
        if (!pinned || p == null || h == null || !(h.placement() instanceof Placement.Screen ps)) return null;
        var window = Minecraft.getInstance().getWindow();
        float[] xy = ps.resolve(window.getGuiScaledWidth(), window.getGuiScaledHeight(), p.canvas().width(), p.canvas().height());
        return new int[] { (int) xy[0], (int) xy[1],
                (int) Math.ceil(p.canvas().width() * ps.scale()), (int) Math.ceil(p.canvas().height() * ps.scale()) };
    }

    /** S2C close_screen action: shut whatever screen is open, the way Esc would — never our own dialog. */
    public static void handleCloseScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null && !(mc.screen instanceof DialogScreen)) mc.screen.onClose();
    }

    /** Replace our own screen without {@link DialogScreen#removed()} reading it as the player leaving. */
    private static void swapScreen(Minecraft mc, @Nullable net.minecraft.client.gui.screens.Screen next) {
        swappingScreen = true;
        try { mc.setScreen(next); } finally { swappingScreen = false; }
    }

    /** Called from {@link DialogScreen#removed()}: our screen went away and it was not us. */
    static void onScreenLost() {
        if (!swappingScreen) screenLost = true;
    }

    /** Input for a walk-around dialog: the crosshair is the pointer, and the keyboard stays out of the way. */
    private static final class InWorldInput implements OverlayInputHandler {
        @Override
        public boolean onKeyPressed(int key, int modifiers) {
            // Without a screen behind it, nothing else would ever tell the server the player walked off.
            // (The overlay layer swallows a consumed key until release, so Esc's repeats do not open the
            // pause menu on the frame after this closes the dialog.)
            if (key == KEY_ESCAPE) { requestClose(); return true; }
            if (key != KEY_ENTER && key != KEY_NUMPAD_ENTER) return false;
            DialogPresentation p = presentation;
            if (p == null) return false;
            if (!p.fullyRevealed()) { p.revealAll(); return true; }
            if (current != null && current.view().canContinue()) choose(DialogPayloads.Choose.CONTINUE);
            return true;
        }

        @Override
        public boolean onMouseClicked(int button, double canvasX, double canvasY) {
            // Left or right: the conversation was opened by right-clicking the NPC, and the billboard hangs
            // right above it, so a right-click on an option is the natural gesture. Not claiming it also let
            // the click through to the NPC, which re-opened the conversation from the start.
            if (button != 0 && button != 1) return false;
            DialogPresentation p = presentation;
            if (p == null) return false;
            if (!p.fullyRevealed()) { p.revealAll(); return true; }
            // Swallow a click anywhere on the panel even if it missed a row, so aiming at the dialog never
            // swings at whatever is behind it.
            pick(p, p.rowAt((float) canvasX, (float) canvasY));
            return true;
        }
    }

    /** Send the option a row stands for. A row index of -1, or a disabled row, does nothing. */
    static void pick(DialogPresentation p, int row) {
        if (row < 0 || row >= p.rows().size()) return;
        DialogPresentation.Row r = p.rows().get(row);
        if (!r.enabled()) return;
        choose(r.optionIndex());
    }

    /** Overlay canvases need per-frame ticking; called from the HUD render hook. */
    public static void tickOverlay(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        // Drained even with no dialog up, so presses queued elsewhere cannot toggle a later one blind.
        while (NpcsLdKeys.TOGGLE_PINNED.consumeClick()) togglePinnedHidden();
        // No screen at all means the player is back in the game: the Esc chain is over.
        if (mc.screen == null) inPauseChain = false;
        if (dialogLevel != null && mc.level != dialogLevel) {
            // Nothing clears these statics when the player leaves a world, and entity ids are reused — a
            // stale dialog would otherwise reattach itself to whatever holds its NPC's id in the next one.
            // A dimension change on a live connection is different: the session is still there, so adopt
            // the new level and let the leash decide whether the NPC is still reachable.
            if (mc.getConnection() == null) { forget(); return; }
            dialogLevel = mc.level;
        }
        if (screenLost) {
            screenLost = false;
            // Our blocking screen was replaced by something we did not open (a death screen, most often).
            // If a new line had arrived meanwhile it would have built a fresh DialogScreen, so its absence
            // here really does mean the conversation is over.
            if (current != null && overlay == null && !(mc.screen instanceof DialogScreen)) {
                requestClose();
                return;
            }
        }
        DialogPresentation p = presentation;
        CanvasOverlay.Handle h = overlay;
        if (p == null) return;
        if (h == null) {
            // Hidden with the keybind: the panel is gone but the conversation is not — the text keeps
            // revealing and auto-continue keeps pacing, so hiding a line can never stall the graph.
            if (pinned && hiddenByPlayer && current != null) {
                p.tick(partialTick);
                tickAutoContinue();
            }
            return;
        }
        // Dialogs are sized to the window (DialogPlacements.uiFactor), and a placement bakes its scale at
        // creation — so a GUI-scale change or window resize mid-line rebuilds the overlay's placement.
        if (mc.getWindow().getGuiScaledHeight() != lastUiHeight && current != null
                && !(h.placement() instanceof Placement.InWorld)) {
            rebuildOverlay();
            h = overlay;
        }
        p.tick(partialTick);

        if (pinned) {
            // No crosshair hover, no leash — the whole point is walking away. Auto-continue keeps running
            // even under a foreign screen (a quest step often opens one: crafting table, quest book), and
            // walking off is the server's call via the wait_for abandon radius.
            tickAutoContinue();
            return;
        }

        // Gui.render still runs with the inventory or the pause menu open, while both input mixins bail on
        // an open screen. Without this the dialog would keep hovering, timing out and answering itself
        // behind a menu the player cannot dismiss it from.
        if (mc.screen != null) return;

        float[] at = CanvasOverlay.crosshairPoint(p.canvas(), h.placement());
        p.hover(at == null ? -1 : p.rowAt(at[0], at[1]));
        leash();
        tickAutoContinue();
    }

    /**
     * VectorLib's client disconnect event: {@link #tickOverlay} runs from the HUD stage, which stops
     * firing the moment the player leaves a server, so without this a pinned line (drawn over any
     * screen) kept hovering over the title and server-list screens after a disconnect. VectorLib hides
     * the overlay itself on the same event; this drops the session state that would otherwise reattach
     * to a reused entity id in the next world.
     */
    public static void onDisconnected() {
        forget();
    }

    /**
     * Close a walk-around conversation once its NPC is gone or far behind. The billboard simply stops
     * drawing at that point, and an abandoned session would sit on the server blocking the next one.
     */
    private static void leash() {
        DialogPayloads.Update u = current;
        if (u == null || u.npcEntityId() < 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        Entity npc = mc.level.getEntity(u.npcEntityId());
        if (npc == null || npc.isRemoved() || npc.distanceToSqr(mc.player) > LEASH * LEASH) requestClose();
    }

    /** Advance a self-continuing line once its text has been readable for the time the author set. */
    /**
     * Whether left clicks on an open screen belong to the dialog right now: a shown pinned line that continues by
     * itself (has auto-continue and nothing left to pick). Lines that hand off to a Wait For never take clicks — the
     * player needs them for the task. Not while the player tucked the line away or stepped into the pause menu, and
     * never in the world (only screens call this): pinned lines also run free-walk quests.
     */
    public static boolean takesClicks() {
        DialogPayloads.Update u = current;
        return pinned && u != null && presentation != null && overlay != null && !hiddenByPlayer && !inPauseChain
                && !autoContinued && u.view().autoContinueTicks() > 0 && u.view().canContinue();
    }

    /**
     * A left click on a line that continues by itself: the first finishes the typing, the next moves on — like the
     * timer running out, only sooner. Returns whether the click was used (so the screen doesn't get it).
     */
    public static boolean clickToContinue() {
        if (!takesClicks()) return false;
        DialogPresentation p = presentation;
        if (!p.fullyRevealed()) {
            p.revealAll();
            return true;
        }
        autoContinued = true;
        choose(DialogPayloads.Choose.CONTINUE);
        return true;
    }

    static void tickAutoContinue() {
        DialogPayloads.Update u = current;
        DialogPresentation p = presentation;
        if (u == null || p == null || autoContinued) return;
        int ticks = u.view().autoContinueTicks();
        // canContinue is 'no option the player could still pick', which is the right test: a line whose
        // options are all condition-disabled shows dead rows and would otherwise be a dead end.
        if (ticks <= 0 || !u.view().canContinue()) return;
        long revealedAt = p.revealedAt();
        if (revealedAt < 0) return; // still typing
        var level = Minecraft.getInstance().level;
        if (level == null || level.getGameTime() - revealedAt < ticks) return;
        autoContinued = true;
        choose(DialogPayloads.Choose.CONTINUE);
    }

    public static void handleClose(DialogPayloads.Close payload) {
        net.ledok.npcsld.client.watch.ClientWatches.clear(payload.sessionId());
        if (current == null || current.sessionId() != payload.sessionId()) return;
        forget();
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof DialogScreen) swapScreen(mc, null);
    }

    /** Drop every trace of the conversation without telling the server (it already knows, or is gone). */
    private static void forget() {
        current = null;
        presentation = null;
        dialogLevel = null;
        pinned = false;
        hiddenByPlayer = false;
        net.ledok.npcsld.client.watch.ClientWatches.clearAll();
        hideOverlay();
        showSpotlight(java.util.Optional.empty());
    }

    private static void showSpotlight(java.util.Optional<String> part) {
        if (spotlight != null) { spotlight.close(); spotlight = null; }
        part.ifPresent(id -> spotlight = net.ledok.vectorlib.client.presentation.Spotlight.show(id));
    }

    private static void hideOverlay() {
        if (overlay != null) { overlay.hide(); overlay = null; }
    }

    /** S2C wait_for progress: draw/refresh the bar on the current line's presentation. */
    public static void handleWaitProgress(DialogPayloads.WaitProgress payload) {
        DialogPresentation p = presentation;
        if (p == null || current == null || current.sessionId() != payload.sessionId()) return;
        p.progress(net.ledok.npcsld.client.watch.ClientKeyText.apply(payload.label(), false, p.style().placement().itemLight(),
                        npcFace(current.npcEntityId())),
                payload.current(), payload.target());
    }

    /** The face {@code {npc_head}} shows for the conversation's NPC; null when there is none or it isn't loaded here. */
    private static net.ledok.npcsld.client.dialog.InlineIcons.@org.jetbrains.annotations.Nullable NpcFace npcFace(int npcEntityId) {
        var level = Minecraft.getInstance().level;
        return npcEntityId < 0 || level == null ? null
                : net.ledok.npcsld.client.dialog.InlineIcons.NpcFace.of(level.getEntity(npcEntityId));
    }

    public static void choose(int index) {
        if (current == null) return;
        if (index >= 0) {
            // The player's own picked answer belongs in the history between the NPC's lines, as its option showed it.
            var player = Minecraft.getInstance().player;
            current.view().options().stream().filter(o -> o.index() == index).findFirst().ifPresent(o ->
                    pushHistory(player != null ? player.getName() : net.minecraft.network.chat.Component.empty(),
                            net.ledok.npcsld.client.watch.ClientKeyText.apply(o.text(), false,
                                    net.ledok.npcsld.client.dialog.InlineIcons.DEFAULT_ITEM_LIGHT, npcFace(current.npcEntityId()))));
        }
        DialogNetwork.INSTANCE.sendToServer(new DialogPayloads.Choose(current.sessionId(), current.viewId(), index));
    }

    /** Player closed the screen or walked away: tell the server and forget the session. */
    public static void requestClose() {
        if (current != null) {
            DialogNetwork.INSTANCE.sendToServer(new DialogPayloads.CloseRequest(current.sessionId()));
            forget();
        }
    }
}
