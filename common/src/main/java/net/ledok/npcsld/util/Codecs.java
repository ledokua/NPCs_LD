package net.ledok.npcsld.util;

import net.ledok.vectorlib.text.MarkdownText;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

import java.util.Locale;

/** Codec helpers shared by every type in the mod. */
public final class Codecs {
    private Codecs() {}

    /**
     * An enum serialized as its lowercase constant name — {@code SPELL_BOOK} ↔ {@code "spell_book"}. The
     * same wire form as {@code StringRepresentable.fromEnum} with a lowercase {@code getSerializedName},
     * without every enum having to implement it.
     */
    public static <E extends Enum<E>> Codec<E> lowercaseEnum(Class<E> type) {
        return Codec.STRING.comapFlatMap(s -> {
            try { return DataResult.success(Enum.valueOf(type, s.toUpperCase(Locale.ROOT))); }
            catch (IllegalArgumentException e) { return DataResult.error(() -> "Unknown " + type.getSimpleName() + ": " + s); }
        }, Codecs::key);
    }

    /**
     * An equipment slot by its vanilla name ({@code mainhand}, {@code offhand}, {@code head}, {@code chest},
     * {@code legs}, {@code feet}); an unknown name is a codec error, not an exception. {@code body} (the animal
     * armor slot) is refused because the NPC uses the player model, which has no such slot.
     */
    public static final Codec<net.minecraft.world.entity.EquipmentSlot> EQUIPMENT_SLOT = Codec.STRING.comapFlatMap(s -> {
        for (var slot : net.minecraft.world.entity.EquipmentSlot.values()) {
            if (slot.getName().equals(s)) {
                return slot == net.minecraft.world.entity.EquipmentSlot.BODY
                        ? DataResult.error(() -> "Equipment slot 'body' is not available on NPCs")
                        : DataResult.success(slot);
            }
        }
        return DataResult.error(() -> "Unknown equipment slot: " + s + " (expected mainhand, offhand, head, chest, legs or feet)");
    }, net.minecraft.world.entity.EquipmentSlot::getName);

    /**
     * Authored text ({@code text}, {@code speaker}, option/bubble/message text, NPC names): a Markdown string, or a
     * vanilla text-component object for what Markdown can't express. See {@link MarkdownText#CODEC}.
     */
    public static final Codec<net.minecraft.network.chat.Component> TEXT = MarkdownText.CODEC;

    /** The serialized form of an enum constant: its name, lowercase. */
    public static String key(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT);
    }
}
