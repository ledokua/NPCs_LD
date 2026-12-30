package net.ledok.npcsld.quest;

import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * One quest as a player sees it: the row in the journal, the lines of the HUD list, the mark over the NPC. Only a view:
 * whoever owns the quest (an addon, see {@link QuestJournal}) keeps its state and says it anew when it changes.
 *
 * @param id          the quest; pins are kept by it, so it must stay the same between sessions
 * @param category    the heading it is listed under
 * @param description the quest's words, already resolved; may be empty
 * @param objectives  what is to be done now; may be empty for a quest not taken yet
 * @param giver       who gives it and hears the end of it, as shown; may be empty
 * @param giverAt     where the giver stands
 * @param target      where the current step leads; the HUD list counts the way to it
 * @param rewards     items shown as reward cards
 * @param notes       further lines under the rewards ("120 coins", "Opens levels up to 40")
 * @param recipients  whom it can be handed to, when that is a choice; empty when the giver takes it as usual
 * @param endsAt      the game time ({@code level.getGameTime()}) it fails at; empty for no hurry
 * @param after       quests this one comes after: the lines of the journal's map, which is there once any quest has some
 * @param branch      the part of the map it stands in, usually named for whoever gives it; empty = with those before it
 * @param mapOnly     stands on the map alone, for a quest the player is only to see coming
 */
public record JournalEntry(ResourceLocation id, Category category, Component title, Status status, Component description,
                           List<Objective> objectives, Component giver, Optional<Place> giverAt, Optional<Place> target,
                           List<ItemStack> rewards, List<Component> notes, List<Recipient> recipients, Optional<Long> endsAt,
                           List<ResourceLocation> after, Component branch, boolean mapOnly) {

    /** Ticks until it fails, as of this game time; -1 for no hurry. */
    public long left(long gameTime) {
        return endsAt.map(t -> Math.max(0, t - gameTime)).orElse(-1L);
    }

    /** In the order they are listed within a category. */
    public enum Status {
        /** Everything is done: go to {@link JournalEntry#target()} and hand it in. Marked "?" over the NPC. */
        READY,
        /** Taken. A grey "?" over the NPC. */
        ACTIVE,
        /** May be taken now. Marked "!" over the giver. */
        AVAILABLE,
        /** Known, but not open yet; the description says what is missing. */
        LOCKED,
        COMPLETED,
        FAILED;

        /** Listed in the HUD list and pinnable. */
        public boolean taken() {
            return this == READY || this == ACTIVE;
        }

        /** Behind the player, whichever way it went. */
        public boolean over() {
            return this == COMPLETED || this == FAILED;
        }

        private static final Status[] ALL = values();
        static final StreamCodec<io.netty.buffer.ByteBuf, Status> STREAM_CODEC =
                ByteBufCodecs.idMapper(i -> ALL[Math.floorMod(i, ALL.length)], Status::ordinal);
    }

    /** @param icon drawn beside the heading and the quest's name in the HUD list; may be empty */
    public record Category(String id, Component title, ItemStack icon) {
        static final StreamCodec<RegistryFriendlyByteBuf, Category> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Category::id, ComponentSerialization.TRUSTED_STREAM_CODEC, Category::title,
                ItemStack.OPTIONAL_STREAM_CODEC, Category::icon, Category::new);
    }

    /** @param note a dim line under the objective: a hint, or what went wrong; empty for none */
    public record Objective(Component text, int current, int amount, Component note) {
        static final StreamCodec<RegistryFriendlyByteBuf, Objective> STREAM_CODEC = StreamCodec.composite(
                ComponentSerialization.TRUSTED_STREAM_CODEC, Objective::text, ByteBufCodecs.VAR_INT, Objective::current,
                ByteBufCodecs.VAR_INT, Objective::amount, ComponentSerialization.TRUSTED_STREAM_CODEC, Objective::note,
                Objective::new);

        public boolean done() {
            return current >= amount;
        }

        /** Only things counted beyond one are worth a number and a bar. */
        public boolean counted() {
            return amount > 1;
        }
    }

    /**
     * A spot, an NPC, or both: the position is what the NPC was last seen at, and the client follows the living one when
     * it is near. An NPC without a position gets its mark but no distance — for servers that don't tell where people live.
     */
    public record Place(Optional<GlobalPos> at, Optional<UUID> npc) {
        static final StreamCodec<RegistryFriendlyByteBuf, Place> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.optional(GlobalPos.STREAM_CODEC), Place::at, ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), Place::npc,
                Place::new);

        public static Place at(GlobalPos pos) {
            return new Place(Optional.of(pos), Optional.empty());
        }
    }

    /** Whose regard will change by a choice, and which way. @param amount the points; 0 when the player isn't to know */
    public record Effect(Component who, boolean up, int amount) {
        static final StreamCodec<RegistryFriendlyByteBuf, Effect> STREAM_CODEC = StreamCodec.composite(
                ComponentSerialization.TRUSTED_STREAM_CODEC, Effect::who, ByteBufCodecs.BOOL, Effect::up,
                ByteBufCodecs.VAR_INT, Effect::amount, Effect::new);

        /** "▲ Smith" in green, "▼ Mayor -10" in red. */
        public Component line() {
            var out = Component.literal(up ? "▲ " : "▼ ").append(who);
            if (amount != 0) out.append(" " + (amount > 0 ? "+" : "") + amount);
            return out.withStyle(s -> s.withColor(up ? 0x4C9A4C : 0xCC5544));
        }
    }

    /** One of those a quest can be handed to, and what comes of it. */
    public record Recipient(Component name, Optional<Place> at, List<Effect> effects, List<ItemStack> rewards, List<Component> notes) {
        static final StreamCodec<RegistryFriendlyByteBuf, Recipient> STREAM_CODEC = StreamCodec.composite(
                ComponentSerialization.TRUSTED_STREAM_CODEC, Recipient::name, ByteBufCodecs.optional(Place.STREAM_CODEC), Recipient::at,
                Effect.STREAM_CODEC.apply(ByteBufCodecs.list()), Recipient::effects, ItemStack.OPTIONAL_LIST_STREAM_CODEC, Recipient::rewards,
                ComponentSerialization.TRUSTED_STREAM_CODEC.apply(ByteBufCodecs.list()), Recipient::notes, Recipient::new);

        public Recipient { effects = List.copyOf(effects); rewards = List.copyOf(rewards); notes = List.copyOf(notes); }

        boolean sameAs(Recipient o) {
            return name.equals(o.name) && at.equals(o.at) && effects.equals(o.effects) && ItemStack.listMatches(rewards, o.rewards) && notes.equals(o.notes);
        }
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, JournalEntry> STREAM_CODEC = StreamCodec.of((b, e) -> {
        ResourceLocation.STREAM_CODEC.encode(b, e.id);
        Category.STREAM_CODEC.encode(b, e.category);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, e.title);
        Status.STREAM_CODEC.encode(b, e.status);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, e.description);
        Objective.STREAM_CODEC.apply(ByteBufCodecs.list()).encode(b, e.objectives);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, e.giver);
        ByteBufCodecs.optional(Place.STREAM_CODEC).encode(b, e.giverAt);
        ByteBufCodecs.optional(Place.STREAM_CODEC).encode(b, e.target);
        ItemStack.OPTIONAL_LIST_STREAM_CODEC.encode(b, e.rewards);
        ComponentSerialization.TRUSTED_STREAM_CODEC.apply(ByteBufCodecs.list()).encode(b, e.notes);
        Recipient.STREAM_CODEC.apply(ByteBufCodecs.list()).encode(b, e.recipients);
        ByteBufCodecs.optional(ByteBufCodecs.VAR_LONG).encode(b, e.endsAt);
        ResourceLocation.STREAM_CODEC.apply(ByteBufCodecs.list()).encode(b, e.after);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, e.branch);
        b.writeBoolean(e.mapOnly);
    }, b -> new JournalEntry(ResourceLocation.STREAM_CODEC.decode(b), Category.STREAM_CODEC.decode(b),
            ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b), Status.STREAM_CODEC.decode(b),
            ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b), Objective.STREAM_CODEC.apply(ByteBufCodecs.list()).decode(b),
            ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b), ByteBufCodecs.optional(Place.STREAM_CODEC).decode(b),
            ByteBufCodecs.optional(Place.STREAM_CODEC).decode(b), ItemStack.OPTIONAL_LIST_STREAM_CODEC.decode(b),
            ComponentSerialization.TRUSTED_STREAM_CODEC.apply(ByteBufCodecs.list()).decode(b),
            Recipient.STREAM_CODEC.apply(ByteBufCodecs.list()).decode(b), ByteBufCodecs.optional(ByteBufCodecs.VAR_LONG).decode(b),
            ResourceLocation.STREAM_CODEC.apply(ByteBufCodecs.list()).decode(b),
            ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b), b.readBoolean()));

    public JournalEntry {
        objectives = List.copyOf(objectives);
        rewards = List.copyOf(rewards);
        notes = List.copyOf(notes);
        recipients = List.copyOf(recipients);
        after = List.copyOf(after);
    }

    /** Everything an entry must have; the rest is empty until said. */
    public static Builder of(ResourceLocation id, Category category, Component title, Status status) {
        return new Builder(id, category, title, status);
    }

    /** Equal to the eye: {@link ItemStack} has no {@code equals} of its own. */
    public boolean sameAs(JournalEntry o) {
        return id.equals(o.id) && category.id.equals(o.category.id) && category.title.equals(o.category.title)
                && ItemStack.matches(category.icon, o.category.icon) && title.equals(o.title) && status == o.status
                && description.equals(o.description) && objectives.equals(o.objectives) && giver.equals(o.giver)
                && Objects.equals(giverAt, o.giverAt) && Objects.equals(target, o.target)
                && ItemStack.listMatches(rewards, o.rewards) && notes.equals(o.notes) && sameRecipients(o)
                && after.equals(o.after) && branch.equals(o.branch) && mapOnly == o.mapOnly
                // A clock looked at a moment earlier or later is the same clock.
                && endsAt.isPresent() == o.endsAt.isPresent() && (endsAt.isEmpty() || Math.abs(endsAt.get() - o.endsAt.get()) <= 20);
    }

    private boolean sameRecipients(JournalEntry o) {
        if (recipients.size() != o.recipients.size()) return false;
        for (int i = 0; i < recipients.size(); i++) if (!recipients.get(i).sameAs(o.recipients.get(i))) return false;
        return true;
    }

    public static final class Builder {
        private final ResourceLocation id;
        private final Category category;
        private final Component title;
        private final Status status;
        private Component description = Component.empty();
        private Component giver = Component.empty();
        private Optional<Place> giverAt = Optional.empty();
        private Optional<Place> target = Optional.empty();
        private final List<Objective> objectives = new java.util.ArrayList<>();
        private final List<ItemStack> rewards = new java.util.ArrayList<>();
        private final List<Component> notes = new java.util.ArrayList<>();
        private final List<Recipient> recipients = new java.util.ArrayList<>();
        private Optional<Long> endsAt = Optional.empty();
        private List<ResourceLocation> after = List.of();
        private Component branch = Component.empty();
        private boolean mapOnly;

        private Builder(ResourceLocation id, Category category, Component title, Status status) {
            this.id = id;
            this.category = category;
            this.title = title;
            this.status = status;
        }

        public Builder description(Component text) { description = text; return this; }
        public Builder giver(Component name, @org.jetbrains.annotations.Nullable Place at) { giver = name; giverAt = Optional.ofNullable(at); return this; }
        public Builder target(@org.jetbrains.annotations.Nullable Place at) { target = Optional.ofNullable(at); return this; }
        public Builder objective(Component text, int current, int amount) { return objective(text, current, amount, Component.empty()); }
        public Builder objective(Component text, int current, int amount, Component note) { objectives.add(new Objective(text, current, amount, note)); return this; }
        public Builder reward(ItemStack stack) { if (!stack.isEmpty()) rewards.add(stack.copy()); return this; }
        public Builder note(Component line) { notes.add(line); return this; }
        public Builder recipient(Recipient who) { recipients.add(who); return this; }
        /** The game time it fails at. */
        public Builder endsAt(long gameTime) { endsAt = Optional.of(gameTime); return this; }

        /** The quests it comes after, by their ids in the journal; those the player does not have there are no harm. */
        public Builder after(List<ResourceLocation> quests) { after = quests; return this; }
        /** Its part of the map: a storyline, or whoever gives it. */
        public Builder branch(Component name) { branch = name; return this; }
        /** Only on the map, not in the lists. */
        public Builder mapOnly() { mapOnly = true; return this; }

        public JournalEntry build() {
            return new JournalEntry(id, category, title, status, description, objectives, giver, giverAt, target, rewards, notes, recipients, endsAt, after, branch, mapOnly);
        }
    }
}
