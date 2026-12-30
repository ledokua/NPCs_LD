package net.ledok.npcsld.quest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.condition.ItemCondition;
import net.ledok.npcsld.util.Codecs;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.ToIntFunction;

/**
 * What a player is asked to do between one quest node and the next: the fields a {@code quest_start} and every
 * {@code quest_step} share.
 *
 * @param text       the journal's words while this step lasts; empty keeps the last ones
 * @param objectives what is to be done; none means the way on leads through a conversation
 * @param mode       which of them the step waits for
 * @param target     where to go while nothing more exact is known
 */
public record QuestStage(Component text, List<QuestObjective> objectives, Mode mode, Optional<QuestTarget> target) {
    public enum Mode {
        /** Every one that is not optional, in any order. */
        ALL,
        /** One is enough. */
        ANY,
        /** One after another; the next is shown, and counted, once the one before is done. */
        IN_ORDER;

        public static final Codec<Mode> CODEC = Codecs.lowercaseEnum(Mode.class);
    }

    public static final QuestStage EMPTY = new QuestStage(Component.empty(), List.of(), Mode.ALL, Optional.empty());

    public static final MapCodec<QuestStage> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codecs.TEXT.optionalFieldOf("text", Component.empty()).forGetter(QuestStage::text),
            QuestObjective.CODEC.listOf().optionalFieldOf("objectives", List.of()).forGetter(QuestStage::objectives),
            Mode.CODEC.optionalFieldOf("mode", Mode.ALL).forGetter(QuestStage::mode),
            QuestTarget.CODEC.optionalFieldOf("target").forGetter(QuestStage::target)
    ).apply(i, QuestStage::new));

    public QuestStage { objectives = List.copyOf(objectives); }

    public QuestStage withText(Component v) { return new QuestStage(v, objectives, mode, target); }
    public QuestStage withObjectives(List<QuestObjective> v) { return new QuestStage(text, v, mode, target); }
    public QuestStage withMode(Mode v) { return new QuestStage(text, objectives, v, target); }
    public QuestStage withTarget(Optional<QuestTarget> v) { return new QuestStage(text, objectives, mode, v); }

    /** Whether the step is done, given which objectives are. */
    public boolean fulfilled(boolean[] done) {
        if (mode == Mode.ANY) {
            for (int i = 0; i < done.length; i++) if (done[i] && !objectives.get(i).optional()) return true;
            return objectives.stream().allMatch(QuestObjective::optional);
        }
        for (int i = 0; i < done.length; i++) if (!done[i] && !objectives.get(i).optional()) return false;
        return true;
    }

    /**
     * The done objectives whose items a hand-in takes: all of them, but with {@link Mode#ANY} only one of those of which one
     * is enough, and one that costs nothing more if there is such a one.
     *
     * @param counts how far each is; for {@code hand_in}, what was given
     */
    public List<Integer> paid(boolean[] done, long[] counts) {
        List<Integer> out = new ArrayList<>();
        int one = -1;
        for (int i = 0; i < done.length && i < objectives.size(); i++) {
            if (!done[i]) continue;
            QuestObjective o = objectives.get(i);
            if (mode != Mode.ANY || o.optional()) out.add(i);
            else if (one < 0 || costs(one, counts) && !costs(i, counts)) one = i;
        }
        if (one >= 0) out.add(one);
        return out;
    }

    /** Whether its items are still the player's: a {@code hand_in} one costs nothing more only once all of it was given. */
    private boolean costs(int i, long[] counts) {
        QuestObjective o = objectives.get(i);
        return o.condition() instanceof ItemCondition c && !(o.handIn() && counts[i] >= c.count());
    }

    /**
     * Of objectives of which one is enough, the {@code hand_in} one the player's things go to: one they can finish now, else
     * the one furthest along. -1 when nothing is to be given: one is done that costs nothing more, or one is done by what the
     * player carries and none can be finished by giving.
     *
     * @param counts  what was given to each so far
     * @param carried how much the player has of what a condition asks for
     */
    public int whichToGive(boolean[] done, long[] counts, ToIntFunction<ItemCondition> carried) {
        int best = -1;
        double most = 0;
        boolean paidOtherwise = false;
        for (int i = 0; i < done.length && i < objectives.size(); i++) {
            QuestObjective o = objectives.get(i);
            if (o.optional()) continue;
            if (done[i] && !costs(i, counts)) return -1;
            if (!o.handIn() || !(o.condition() instanceof ItemCondition c)) {
                paidOtherwise |= done[i];
                continue;
            }
            double share = Math.min(1, (counts[i] + carried.applyAsInt(c)) / (double) c.count());
            if (share > most) {
                most = share;
                best = i;
            }
        }
        return paidOtherwise && most < 1 ? -1 : best;
    }

    /** Whether objective {@code i} may be worked on: with {@link Mode#IN_ORDER}, not before the ones it follows. */
    public boolean open(int i, boolean[] done) {
        if (mode != Mode.IN_ORDER) return true;
        for (int k = 0; k < i; k++) if (!done[k] && !objectives.get(k).optional()) return false;
        return true;
    }
}
