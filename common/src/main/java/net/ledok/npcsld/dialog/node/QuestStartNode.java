package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.dialog.NodePos;
import net.ledok.npcsld.dialog.PortDef;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.quest.QuestStage;
import net.ledok.npcsld.util.Codecs;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Optional;

/**
 * Begins a quest, holds what is true of the whole of it, and is its step 1. Flow leaves through {@code next} when the
 * player has the quest now (taken this moment or before), through {@code locked} when they cannot have it.
 */
public final class QuestStartNode extends QuestNode {
    public static final String LOCKED = "locked", FAILED_PORT = "failed";
    /** For {@link Rules#repeatAfter} and {@link Rules#retryAfter}. */
    public static final int NEVER = -1;

    /** What a player is told of who will be glad and who will take offence, before choosing where to hand the quest in. */
    public enum Consequences {
        NONE,
        /** Only which way each one's regard will go. */
        DIRECTION,
        NUMBERS;

        public static final Codec<Consequences> CODEC = Codecs.lowercaseEnum(Consequences.class);
    }

    /** On the journal's map, before the player has the quest or may take it. */
    public enum Ahead {
        /** As the server's settings say. */
        USUAL,
        /** Not a trace. */
        SECRET,
        /** By its name, as long as there is a map at all. */
        OPEN;

        public static final Codec<Ahead> CODEC = Codecs.lowercaseEnum(Ahead.class);
    }

    /**
     * @param title    the quest's name in the journal
     * @param category which heading it stands under: {@code story}, {@code side}, {@code event}… any word; the lang key
     *                 {@code npcs_ld.quest_category.<word>} names it, or the word itself does
     * @param icon     an item drawn beside the title and the heading
     * @param ahead    whether the journal's map tells of it before the player comes to it
     * @param branch   which part of the map it belongs to; empty = that of the NPC it is taken from. The lang key
     *                 {@code npcs_ld.quest_branch.<word>} names it, or the word itself does
     */
    public record About(Component title, String category, Optional<ResourceLocation> icon, Ahead ahead, String branch) {
        static final MapCodec<About> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codecs.TEXT.optionalFieldOf("title", Component.empty()).forGetter(About::title),
                Codec.STRING.optionalFieldOf("category", "side").forGetter(About::category),
                ResourceLocation.CODEC.optionalFieldOf("icon").forGetter(About::icon),
                Ahead.CODEC.optionalFieldOf("ahead", Ahead.USUAL).forGetter(About::ahead),
                Codec.STRING.optionalFieldOf("branch", "").forGetter(About::branch)
        ).apply(i, About::new));

        public About withTitle(Component v) { return new About(v, category, icon, ahead, branch); }
        public About withCategory(String v) { return new About(title, v, icon, ahead, branch); }
        public About withIcon(Optional<ResourceLocation> v) { return new About(title, category, v, ahead, branch); }
        public About withAhead(Ahead v) { return new About(title, category, icon, v, branch); }
        public About withBranch(String v) { return new About(title, category, icon, ahead, v); }
    }

    /**
     * @param after        quests that must have been completed first; once is enough, also while they are repeated
     * @param requires     conditions that must all hold for the quest to be taken
     * @param closes       quests that cannot go together with this one: taking this fails those under way, which can't be
     *                     taken back while this one is under way, and never once this one is completed; it works both ways
     * @param timeLimit    seconds of play from taking it to the end, 0 for no hurry; the clock stands while the player is away
     * @param failOnDeath  dying fails it
     * @param repeatAfter  seconds after completing it until it may be taken again; {@link #NEVER} for once only
     * @param retryAfter   seconds after failing it until it may be taken again; {@link #NEVER} for no second chance
     * @param consequences what is told beforehand of a hand-in's effect on reputations
     */
    public record Rules(List<String> after, List<Condition> requires, List<String> closes, int timeLimit, boolean failOnDeath,
                        int repeatAfter, int retryAfter, Consequences consequences) {
        public static final Rules DEFAULT = new Rules(List.of(), List.of(), List.of(), 0, false, NEVER, 0, Consequences.DIRECTION);

        static final MapCodec<Rules> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.listOf().optionalFieldOf("after", List.of()).forGetter(Rules::after),
                Condition.CODEC.listOf().optionalFieldOf("requires", List.of()).forGetter(Rules::requires),
                Codec.STRING.listOf().optionalFieldOf("closes", List.of()).forGetter(Rules::closes),
                Codec.intRange(0, Integer.MAX_VALUE).optionalFieldOf("time_limit", 0).forGetter(Rules::timeLimit),
                Codec.BOOL.optionalFieldOf("fail_on_death", false).forGetter(Rules::failOnDeath),
                Codec.intRange(NEVER, Integer.MAX_VALUE).optionalFieldOf("repeat_after", NEVER).forGetter(Rules::repeatAfter),
                Codec.intRange(NEVER, Integer.MAX_VALUE).optionalFieldOf("retry_after", 0).forGetter(Rules::retryAfter),
                Consequences.CODEC.optionalFieldOf("consequences", Consequences.DIRECTION).forGetter(Rules::consequences)
        ).apply(i, Rules::new));

        public Rules { after = List.copyOf(after); requires = List.copyOf(requires); closes = List.copyOf(closes); }

        public Rules withAfter(List<String> v) { return new Rules(v, requires, closes, timeLimit, failOnDeath, repeatAfter, retryAfter, consequences); }
        public Rules withRequires(List<Condition> v) { return new Rules(after, v, closes, timeLimit, failOnDeath, repeatAfter, retryAfter, consequences); }
        public Rules withCloses(List<String> v) { return new Rules(after, requires, v, timeLimit, failOnDeath, repeatAfter, retryAfter, consequences); }
        public Rules withTimeLimit(int v) { return new Rules(after, requires, closes, v, failOnDeath, repeatAfter, retryAfter, consequences); }
        public Rules withFailOnDeath(boolean v) { return new Rules(after, requires, closes, timeLimit, v, repeatAfter, retryAfter, consequences); }
        public Rules withRepeatAfter(int v) { return new Rules(after, requires, closes, timeLimit, failOnDeath, v, retryAfter, consequences); }
        public Rules withRetryAfter(int v) { return new Rules(after, requires, closes, timeLimit, failOnDeath, repeatAfter, v, consequences); }
        public Rules withConsequences(Consequences v) { return new Rules(after, requires, closes, timeLimit, failOnDeath, repeatAfter, retryAfter, v); }
    }

    public static final MapCodec<QuestStartNode> CODEC = noticingGaps(RecordCodecBuilder.mapCodec(i -> i.group(
            Common.CODEC.forGetter(n -> n.common),
            QUEST_ID.fieldOf("quest").forGetter(QuestNode::quest),
            About.CODEC.forGetter(QuestStartNode::about),
            Rules.CODEC.forGetter(QuestStartNode::rules),
            QuestStage.CODEC.forGetter(QuestStartNode::stage)
    ).apply(i, QuestStartNode::new)));

    public static final List<PortDef> PORTS = List.of(PortDef.flowIn(PortDef.IN), PortDef.flowOut(PortDef.NEXT),
            PortDef.flowOut(ADVANCED), PortDef.flowOut(LOCKED), PortDef.flowOut(FAILED_PORT));

    private final About about;
    private final Rules rules;
    private final QuestStage stage;

    public QuestStartNode(Common common, String quest, About about, Rules rules, QuestStage stage) {
        super(common, quest);
        this.about = about;
        this.rules = rules;
        this.stage = stage;
    }

    public About about() { return about; }
    public Rules rules() { return rules; }
    public QuestStage stage() { return stage; }

    public QuestStartNode withAbout(About v) { return new QuestStartNode(common, quest, v, rules, stage); }
    public QuestStartNode withRules(Rules v) { return new QuestStartNode(common, quest, about, v, stage); }
    public QuestStartNode withStage(QuestStage v) { return new QuestStartNode(common, quest, about, rules, v); }

    @Override public QuestStartNode withQuest(String v) { return new QuestStartNode(common, v, about, rules, stage); }
    @Override public NodeType<?> type() { return NodeTypes.QUEST_START; }
    @Override public QuestStartNode withPos(NodePos pos) { return new QuestStartNode(common.withPos(pos), quest, about, rules, stage); }
    @Override public QuestStartNode withId(String id) { return new QuestStartNode(common.withId(id), quest, about, rules, stage); }
}
