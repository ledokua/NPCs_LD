package net.ledok.npcsld.client.dialog;

import net.ledok.npcsld.network.DialogPayloads;
import net.ledok.npcsld.util.ItemPlaceholders;
import net.ledok.vectorlib.text.TextSize;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Shows a {@code message} action on this client: {@code {t:}} markers resolved in this client's language, {@code {item:}}
 * placeholders from those values turned into chat item names, sizes
 * dropped (vanilla draws normal-size text), then handed to vanilla the way its own packets are — chat and action bar
 * through the chat listener (so the chat visibility option, narration and other mods' system-message hooks apply),
 * titles through the HUD.
 */
public final class ClientMessages {
    private ClientMessages() {}

    public static void show(DialogPayloads.NpcMessage message) {
        Minecraft mc = Minecraft.getInstance();
        // Item placeholders again: a {t:} value only this client knows was never seen by the server's pass.
        Component text = TextSize.strip(ItemPlaceholders.toChat(ClientLangText.resolve(message.text())));
        switch (message.display()) {
            case CHAT -> mc.getChatListener().handleSystemMessage(text, false);
            case ACTIONBAR -> mc.getChatListener().handleSystemMessage(text, true);
            case TITLE -> mc.gui.setTitle(text);
        }
    }
}
