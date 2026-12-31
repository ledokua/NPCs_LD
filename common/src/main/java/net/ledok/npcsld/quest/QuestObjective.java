package net.ledok.npcsld.quest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.util.Codecs;
import net.minecraft.network.chat.Component;

import java.util.Optional;

/**
 * One thing to be done in a quest's step.
 *
 * @param condition when it is done. One that counts ({@code entity_killed}, {@code item}, {@code hold}…) shows its count,
 *                  and counts from the moment the step began
 * @param text      how the player reads it; left out, it is put together from the condition ("Kill: Zombie")
 * @param id        a name for {@code quest} conditions to ask after it by, for an ending that rewards extra work
 * @param optional  the step does not wait for it
 * @param hidden    not listed until it is done: a find, not a task
 * @param handIn    for an {@code item} condition: the items are given away bit by bit, by the {@code quest_deliver}
 *                  action or at the quest's end, and what was given stays given
 * @param target    where it is to be done; the journal shows the way
 */
public record QuestObjective(Condition condition, Optional<Component> text, Optional<String> id, boolean optional,
                             boolean hidden, boolean handIn, Optional<QuestTarget> target) {
    public static final Codec<QuestObjective> CODEC = RecordCodecBuilder.create(i -> i.group(
            Condition.CODEC.fieldOf("condition").forGetter(QuestObjective::condition),
            Codecs.TEXT.optionalFieldOf("text").forGetter(QuestObjective::text),
            Codec.STRING.optionalFieldOf("id").forGetter(QuestObjective::id),
            Codec.BOOL.optionalFieldOf("optional", false).forGetter(QuestObjective::optional),
            Codec.BOOL.optionalFieldOf("hidden", false).forGetter(QuestObjective::hidden),
            Codec.BOOL.optionalFieldOf("hand_in", false).forGetter(QuestObjective::handIn),
            QuestTarget.CODEC.optionalFieldOf("target").forGetter(QuestObjective::target)
    ).apply(i, QuestObjective::new));

    public static QuestObjective of(Condition condition) {
        return new QuestObjective(condition, Optional.empty(), Optional.empty(), false, false, false, Optional.empty());
    }

    public QuestObjective withCondition(Condition v) { return new QuestObjective(v, text, id, optional, hidden, handIn, target); }
    public QuestObjective withText(Optional<Component> v) { return new QuestObjective(condition, v, id, optional, hidden, handIn, target); }
    public QuestObjective withId(Optional<String> v) { return new QuestObjective(condition, text, v, optional, hidden, handIn, target); }
    public QuestObjective withOptional(boolean v) { return new QuestObjective(condition, text, id, v, hidden, handIn, target); }
    public QuestObjective withHidden(boolean v) { return new QuestObjective(condition, text, id, optional, v, handIn, target); }
    public QuestObjective withHandIn(boolean v) { return new QuestObjective(condition, text, id, optional, hidden, v, target); }
    public QuestObjective withTarget(Optional<QuestTarget> v) { return new QuestObjective(condition, text, id, optional, hidden, handIn, v); }
}
