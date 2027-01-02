package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;
import net.ledok.npcsld.quest.QuestTarget;
import net.ledok.npcsld.util.Codecs;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * One way a quest can end well. A quest may have several, in the dialogs of several NPCs: each pleases somebody and may
 * cost the player somebody else's regard, and only the first one reached counts. Flow leaves through {@code next} the one
 * time the quest is completed here, where the rewards belong; through {@code not_ready} while its objectives are not done;
 * and stops for a player who does not have the quest, so nothing is ever paid twice.
 */
public final class QuestEndNode extends QuestNode {
    public static final String NOT_READY = "not_ready";

    /**
     * @param outcome     a name for this ending, for {@code quest} conditions to ask after; the node's id when empty
     * @param text        what the journal says of the quest from then on
     * @param reputation  whose regard changes and by how much, friends' and rivals' shares coming on top
     * @param takeItems   items the step's objectives asked for are taken from the player
     * @param needsReady  false ends the quest whatever is left to be done
     * @param recipient   who it is handed to, when that is not the NPC whose dialog this node stands in
     * @param listed      false keeps the journal silent about this way out: a secret ending
     * @param fromStep    the first step it can be reached in; the quest's last one when left out
     */
    public record Ending(Optional<String> outcome, Component text, Map<ResourceLocation, Integer> reputation, boolean takeItems,
                         boolean needsReady, Optional<QuestTarget> recipient, boolean listed,
                         Optional<Integer> fromStep) {
        public static final Ending DEFAULT = new Ending(Optional.empty(), Component.empty(), Map.of(), true, true, Optional.empty(), true, Optional.empty());

        static final MapCodec<Ending> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.optionalFieldOf("outcome").forGetter(Ending::outcome),
                Codecs.TEXT.optionalFieldOf("text", Component.empty()).forGetter(Ending::text),
                Codec.unboundedMap(ResourceLocation.CODEC, Codec.INT).optionalFieldOf("reputation", Map.of()).forGetter(Ending::reputation),
                Codec.BOOL.optionalFieldOf("take_items", true).forGetter(Ending::takeItems),
                Codec.BOOL.optionalFieldOf("needs_ready", true).forGetter(Ending::needsReady),
                QuestTarget.CODEC.optionalFieldOf("recipient").forGetter(Ending::recipient),
                Codec.BOOL.optionalFieldOf("listed", true).forGetter(Ending::listed),
                Codec.intRange(FIRST_STEP, MAX_STEP).optionalFieldOf("from_step").forGetter(Ending::fromStep)
        ).apply(i, Ending::new));

        public Ending { reputation = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(reputation)); }

        public Ending withOutcome(Optional<String> v) { return new Ending(v, text, reputation, takeItems, needsReady, recipient, listed, fromStep); }
        public Ending withText(Component v) { return new Ending(outcome, v, reputation, takeItems, needsReady, recipient, listed, fromStep); }
        public Ending withReputation(Map<ResourceLocation, Integer> v) { return new Ending(outcome, text, v, takeItems, needsReady, recipient, listed, fromStep); }
        public Ending withTakeItems(boolean v) { return new Ending(outcome, text, reputation, v, needsReady, recipient, listed, fromStep); }
        public Ending withNeedsReady(boolean v) { return new Ending(outcome, text, reputation, takeItems, v, recipient, listed, fromStep); }
        public Ending withRecipient(Optional<QuestTarget> v) { return new Ending(outcome, text, reputation, takeItems, needsReady, v, listed, fromStep); }
        public Ending withListed(boolean v) { return new Ending(outcome, text, reputation, takeItems, needsReady, recipient, v, fromStep); }
        public Ending withFromStep(Optional<Integer> v) { return new Ending(outcome, text, reputation, takeItems, needsReady, recipient, listed, v); }
    }

    public static final MapCodec<QuestEndNode> CODEC = noticingGaps(RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            QUEST_ID.fieldOf("quest").forGetter(QuestNode::quest),
            Ending.CODEC.forGetter(QuestEndNode::ending)
    ).apply(i, QuestEndNode::new)));

    public static final List<PortDef> PORTS = List.of(PortDef.flowIn(PortDef.IN), PortDef.flowOut(PortDef.NEXT), PortDef.flowOut(NOT_READY));

    private final Ending ending;

    public QuestEndNode(Common common, String quest, Ending ending) {
        super(common, quest);
        this.ending = ending;
    }

    public Ending ending() { return ending; }
    /** The name this ending is remembered by. */
    public String outcome() { return ending.outcome().filter(s -> !s.isBlank()).orElse(id()); }

    public QuestEndNode withEnding(Ending v) { return new QuestEndNode(common, quest, v); }

    @Override public QuestEndNode withQuest(String v) { return new QuestEndNode(common, v, ending); }
    @Override public NodeType<?> type() { return NodeTypes.QUEST_END; }
    @Override public QuestEndNode withPos(NodePos pos) { return new QuestEndNode(common.withPos(pos), quest, ending); }
    @Override public QuestEndNode withId(String id) { return new QuestEndNode(common.withId(id), quest, ending); }
}
