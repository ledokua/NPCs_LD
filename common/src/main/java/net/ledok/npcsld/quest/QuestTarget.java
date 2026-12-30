package net.ledok.npcsld.quest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;
import java.util.UUID;

/**
 * Where something in a quest is, in one of three ways: a spot ({@code x}, {@code y}, {@code z}, and a {@code dimension}
 * when it is not the overworld), one particular {@code npc} by its UUID, or whichever NPC speaks a {@code dialog} — the
 * one to use in files written by hand, since a dialog's id is known before the NPC stands anywhere.
 *
 * @param radius how near counts as being there, in blocks
 */
public record QuestTarget(Optional<Double> x, Optional<Double> y, Optional<Double> z, Optional<ResourceLocation> dimension,
                          Optional<UUID> npc, Optional<ResourceLocation> dialog, double radius) {
    public static final double DEFAULT_RADIUS = 4;

    public static final Codec<QuestTarget> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.DOUBLE.optionalFieldOf("x").forGetter(QuestTarget::x),
            Codec.DOUBLE.optionalFieldOf("y").forGetter(QuestTarget::y),
            Codec.DOUBLE.optionalFieldOf("z").forGetter(QuestTarget::z),
            ResourceLocation.CODEC.optionalFieldOf("dimension").forGetter(QuestTarget::dimension),
            UUIDUtil.STRING_CODEC.optionalFieldOf("npc").forGetter(QuestTarget::npc),
            ResourceLocation.CODEC.optionalFieldOf("dialog").forGetter(QuestTarget::dialog),
            Codec.doubleRange(0.5, 1024).optionalFieldOf("radius", DEFAULT_RADIUS).forGetter(QuestTarget::radius)
    ).apply(i, QuestTarget::new));

    public static QuestTarget at(double x, double y, double z, Optional<ResourceLocation> dimension, double radius) {
        return new QuestTarget(Optional.of(x), Optional.of(y), Optional.of(z), dimension, Optional.empty(), Optional.empty(), radius);
    }

    public static QuestTarget npc(UUID npc) {
        return new QuestTarget(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(npc), Optional.empty(), DEFAULT_RADIUS);
    }

    public static QuestTarget speaker(ResourceLocation dialog) {
        return new QuestTarget(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(dialog), DEFAULT_RADIUS);
    }

    public QuestTarget withRadius(double v) { return new QuestTarget(x, y, z, dimension, npc, dialog, v); }

    public boolean isSpot() { return x.isPresent() && y.isPresent() && z.isPresent(); }

    /** What is wrong with it, or empty. */
    public Optional<String> problem() {
        boolean some = x.isPresent() || y.isPresent() || z.isPresent();
        int ways = (some ? 1 : 0) + (npc.isPresent() ? 1 : 0) + (dialog.isPresent() ? 1 : 0);
        if (ways == 0) return Optional.of("points nowhere: give it x, y and z, an npc, or a dialog");
        if (ways > 1) return Optional.of("points at several things: keep only one of x/y/z, npc and dialog");
        if (some && !isSpot()) return Optional.of("needs all three of x, y and z");
        return Optional.empty();
    }
}
