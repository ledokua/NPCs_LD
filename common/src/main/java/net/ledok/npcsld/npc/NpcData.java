package net.ledok.npcsld.npc;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.UnreadableCondition;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Everything that defines an NPC, stored in its entity NBT and synced to clients. Immutable; use the
 * {@code with*} methods.
 */
public record NpcData(
        Component name,
        boolean nameVisible,
        SkinSource skin,
        ModelType model,
        NpcPose pose,
        Optional<ResourceLocation> dialog,
        Optional<ResourceLocation> style,
        boolean invulnerable,
        float scale,
        boolean noGravity,
        boolean silent,
        Set<EquipmentSlot> hiddenEquipment,
        Optional<ResourceLocation> mobModel,
        Optional<ResourceLocation> reputation,
        List<Condition> visibleWhen
) {
    private static final Codec<EquipmentSlot> SLOT_CODEC = net.ledok.npcsld.util.Codecs.EQUIPMENT_SLOT;

    public static final Codec<NpcData> CODEC = RecordCodecBuilder.create(i -> i.group(
            net.ledok.npcsld.util.Codecs.TEXT.optionalFieldOf("name", Component.literal("NPC")).forGetter(NpcData::name),
            Codec.BOOL.optionalFieldOf("name_visible", true).forGetter(NpcData::nameVisible),
            SkinSource.CODEC.optionalFieldOf("skin", SkinSource.Default.STEVE).forGetter(NpcData::skin),
            ModelType.CODEC.optionalFieldOf("model", ModelType.AUTO).forGetter(NpcData::model),
            NpcPose.CODEC.optionalFieldOf("pose", NpcPose.STANDING).forGetter(NpcData::pose),
            ResourceLocation.CODEC.optionalFieldOf("dialog").forGetter(NpcData::dialog),
            ResourceLocation.CODEC.optionalFieldOf("style").forGetter(NpcData::style),
            Codec.BOOL.optionalFieldOf("invulnerable", true).forGetter(NpcData::invulnerable),
            Codec.floatRange(0.1f, 10f).optionalFieldOf("scale", 1f).forGetter(NpcData::scale),
            Codec.BOOL.optionalFieldOf("no_gravity", false).forGetter(NpcData::noGravity),
            Codec.BOOL.optionalFieldOf("silent", false).forGetter(NpcData::silent),
            SLOT_CODEC.listOf().optionalFieldOf("hidden_equipment", List.of())
                    .xmap(l -> (Set<EquipmentSlot>) new LinkedHashSet<>(l), List::copyOf).forGetter(NpcData::hiddenEquipment),
            ResourceLocation.CODEC.optionalFieldOf("mob_model").forGetter(NpcData::mobModel),
            ResourceLocation.CODEC.optionalFieldOf("reputation").forGetter(NpcData::reputation),
            UnreadableCondition.KEEPING.listOf().lenientOptionalFieldOf("visible_when", List.of()).forGetter(NpcData::visibleWhen)
    ).apply(i, NpcData::new));

    public static final NpcData DEFAULT = new NpcData(Component.literal("NPC"), true, SkinSource.Default.STEVE,
            ModelType.AUTO, NpcPose.STANDING, Optional.empty(), Optional.empty(), true, 1f, false, false, Set.of(), Optional.empty(),
            Optional.empty(), List.of());

    public NpcData withName(Component v) { return new NpcData(v, nameVisible, skin, model, pose, dialog, style, invulnerable, scale, noGravity, silent, hiddenEquipment, mobModel, reputation, visibleWhen); }
    public NpcData withNameVisible(boolean v) { return new NpcData(name, v, skin, model, pose, dialog, style, invulnerable, scale, noGravity, silent, hiddenEquipment, mobModel, reputation, visibleWhen); }
    public NpcData withSkin(SkinSource v) { return new NpcData(name, nameVisible, v, model, pose, dialog, style, invulnerable, scale, noGravity, silent, hiddenEquipment, mobModel, reputation, visibleWhen); }
    public NpcData withModel(ModelType v) { return new NpcData(name, nameVisible, skin, v, pose, dialog, style, invulnerable, scale, noGravity, silent, hiddenEquipment, mobModel, reputation, visibleWhen); }
    public NpcData withPose(NpcPose v) { return new NpcData(name, nameVisible, skin, model, v, dialog, style, invulnerable, scale, noGravity, silent, hiddenEquipment, mobModel, reputation, visibleWhen); }
    public NpcData withDialog(Optional<ResourceLocation> v) { return new NpcData(name, nameVisible, skin, model, pose, v, style, invulnerable, scale, noGravity, silent, hiddenEquipment, mobModel, reputation, visibleWhen); }
    public NpcData withStyle(Optional<ResourceLocation> v) { return new NpcData(name, nameVisible, skin, model, pose, dialog, v, invulnerable, scale, noGravity, silent, hiddenEquipment, mobModel, reputation, visibleWhen); }
    public NpcData withInvulnerable(boolean v) { return new NpcData(name, nameVisible, skin, model, pose, dialog, style, v, scale, noGravity, silent, hiddenEquipment, mobModel, reputation, visibleWhen); }
    public NpcData withScale(float v) { return new NpcData(name, nameVisible, skin, model, pose, dialog, style, invulnerable, v, noGravity, silent, hiddenEquipment, mobModel, reputation, visibleWhen); }
    public NpcData withNoGravity(boolean v) { return new NpcData(name, nameVisible, skin, model, pose, dialog, style, invulnerable, scale, v, silent, hiddenEquipment, mobModel, reputation, visibleWhen); }
    public NpcData withSilent(boolean v) { return new NpcData(name, nameVisible, skin, model, pose, dialog, style, invulnerable, scale, noGravity, v, hiddenEquipment, mobModel, reputation, visibleWhen); }

    public NpcData withEquipmentHidden(EquipmentSlot slot, boolean hide) {
        Set<EquipmentSlot> set = new LinkedHashSet<>(hiddenEquipment);
        if (hide) set.add(slot); else set.remove(slot);
        return new NpcData(name, nameVisible, skin, model, pose, dialog, style, invulnerable, scale, noGravity, silent, set, mobModel, reputation, visibleWhen);
    }

    /** Render as this living entity type instead of the player model (empty = player model). */
    public NpcData withMobModel(Optional<ResourceLocation> v) {
        return new NpcData(name, nameVisible, skin, model, pose, dialog, style, invulnerable, scale, noGravity, silent, hiddenEquipment, v, reputation, visibleWhen);
    }

    /** Whose regard this NPC speaks for; several NPCs may share one. */
    public NpcData withReputation(Optional<ResourceLocation> v) {
        return new NpcData(name, nameVisible, skin, model, pose, dialog, style, invulnerable, scale, noGravity, silent, hiddenEquipment, mobModel, v, visibleWhen);
    }

    /** Only players for whom all of these hold see the NPC; none = everybody does. */
    public NpcData withVisibleWhen(List<Condition> v) {
        return new NpcData(name, nameVisible, skin, model, pose, dialog, style, invulnerable, scale, noGravity, silent, hiddenEquipment, mobModel, reputation, List.copyOf(v));
    }

}
