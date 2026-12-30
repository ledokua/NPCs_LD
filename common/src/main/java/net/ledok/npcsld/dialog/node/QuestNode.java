package net.ledok.npcsld.dialog.node;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

/**
 * A node that belongs to a quest. A quest is nothing but the nodes that name the same {@code quest}, in whichever
 * dialogs they stand, and a player's place in it is the dialog flag of that name: the number of the step, then
 * {@link #COMPLETED} or {@link #FAILED}. So a {@code flag} condition or command reads and changes it like any other flag.
 */
public abstract class QuestNode extends GraphNode {
    public static final String COMPLETED = "completed", FAILED = "failed";
    /** The step a {@code quest_start} stands for. */
    public static final int FIRST_STEP = 1;
    public static final int MAX_STEP = 9999;

    /** Followed by itself, wherever the player is, once the step's objectives are done. */
    public static final String ADVANCED = "advanced";

    private static final String ID = "[a-z0-9_.-]{1,64}";
    /** Any text loads, so that one bad id costs the quest and not the whole dialog; the validator says what is wrong. */
    static final Codec<String> QUEST_ID = Codec.STRING.validate(s -> s.length() <= 256 ? DataResult.success(s)
            : DataResult.error(() -> "Quest id is far too long"));

    public static boolean validId(String s) {
        return s.matches(ID) && !s.equals(COMPLETED) && !s.equals(FAILED);
    }

    protected final String quest;

    protected QuestNode(Common common, String quest) {
        super(common);
        this.quest = quest;
    }

    public String quest() { return quest; }

    public abstract QuestNode withQuest(String quest);
}
