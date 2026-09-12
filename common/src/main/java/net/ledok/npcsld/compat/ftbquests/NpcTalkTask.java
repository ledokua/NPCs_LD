package net.ledok.npcsld.compat.ftbquests;

import dev.ftb.mods.ftblibrary.config.ConfigGroup;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.TeamData;
import dev.ftb.mods.ftbquests.quest.task.AbstractBooleanTask;
import dev.ftb.mods.ftbquests.quest.task.TaskType;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * An FTB Quests task completed by talking to an NPC: starting a conversation whose dialog id matches
 * {@code dialog} (empty = any), with an NPC whose name matches {@code npc_name} (empty = any). Fed by
 * {@code DialogEvents.STARTED}; it cannot be ticked by hand.
 */
public final class NpcTalkTask extends AbstractBooleanTask {
    static TaskType TYPE;

    private String dialog = "";
    private String npcName = "";

    public NpcTalkTask(long id, Quest quest) {
        super(id, quest);
    }

    @Override
    public TaskType getType() { return TYPE; }

    boolean matches(ResourceLocation dialogId, String name) {
        if (!dialog.isBlank() && !dialog.trim().equals(dialogId.toString())) return false;
        return npcName.isBlank() || npcName.trim().equalsIgnoreCase(name);
    }

    @Override
    public void writeData(CompoundTag nbt, HolderLookup.Provider provider) {
        super.writeData(nbt, provider);
        if (!dialog.isEmpty()) nbt.putString("dialog", dialog);
        if (!npcName.isEmpty()) nbt.putString("npc_name", npcName);
    }

    @Override
    public void readData(CompoundTag nbt, HolderLookup.Provider provider) {
        super.readData(nbt, provider);
        dialog = nbt.getString("dialog");
        npcName = nbt.getString("npc_name");
    }

    @Override
    public void writeNetData(RegistryFriendlyByteBuf buffer) {
        super.writeNetData(buffer);
        buffer.writeUtf(dialog, Short.MAX_VALUE);
        buffer.writeUtf(npcName, Short.MAX_VALUE);
    }

    @Override
    public void readNetData(RegistryFriendlyByteBuf buffer) {
        super.readNetData(buffer);
        dialog = buffer.readUtf(Short.MAX_VALUE);
        npcName = buffer.readUtf(Short.MAX_VALUE);
    }

    @Override
    public void fillConfigGroup(ConfigGroup config) {
        super.fillConfigGroup(config);
        config.addString("dialog", dialog, v -> dialog = v, "").setNameKey("npcs_ld.ftbquests.task.dialog");
        config.addString("npc_name", npcName, v -> npcName = v, "").setNameKey("npcs_ld.ftbquests.task.npc_name");
    }

    @Override
    public Component getAltTitle() {
        String what = !npcName.isBlank() ? npcName : !dialog.isBlank() ? dialog : "any NPC";
        return Component.translatable("npcs_ld.ftbquests.task.title").append(": ")
                .append(Component.literal(what).withStyle(ChatFormatting.YELLOW));
    }

    /** Progress only ever arrives through the conversation event. */
    @Override
    public boolean canSubmit(TeamData teamData, ServerPlayer player) { return false; }

    @Override
    public int autoSubmitOnPlayerTick() { return 0; }

    @Override
    public boolean checkOnLogin() { return false; }
}
