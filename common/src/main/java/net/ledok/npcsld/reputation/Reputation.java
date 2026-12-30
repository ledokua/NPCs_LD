package net.ledok.npcsld.reputation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.util.Codecs;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * How one NPC, or a group of them, regards players: a number per player, read as named levels. A file of its own
 * ({@link ReputationManager}), so any number of NPCs may share one, and dialogs only name it.
 *
 * @param title       whose regard it is, as players read it
 * @param description a line for the journal's page of standings
 * @param icon        an item id drawn beside the title; one from a missing mod draws nothing
 * @param min         no player falls below this
 * @param max         no player rises above this
 * @param start       where a player nobody knows begins
 * @param levels      the named steps, each from its {@link Level#at} up to the next one's
 * @param ties        who else hears of it when the number changes
 * @param show        whether players see it in their journal
 * @param numbers     false tells players the level alone, never the points
 */
public record Reputation(Component title, Component description, ResourceLocation icon, int min, int max, int start,
                         List<Level> levels, List<Tie> ties, Show show, boolean numbers) {

    /** When the journal lists it. */
    public enum Show {
        /** Once the player has talked to somebody it belongs to, or the number changed. */
        KNOWN,
        ALWAYS,
        /** Never: for counting behind the scenes. */
        NEVER;

        public static final Codec<Show> CODEC = Codecs.lowercaseEnum(Show.class);
    }

    private static final Codec<Integer> COLOR = Codec.STRING.comapFlatMap(s -> {
        String hex = s.startsWith("#") ? s.substring(1) : s;
        if (!hex.matches("[0-9a-fA-F]{6}")) return DataResult.error(() -> "Not a color, expected \"#rrggbb\": " + s);
        return DataResult.success(Integer.parseInt(hex, 16));
    }, c -> String.format(Locale.ROOT, "#%06x", c & 0xFFFFFF));

    /**
     * @param id    what conditions name it by
     * @param at    the points it begins at
     * @param color 0xRRGGBB
     */
    public record Level(String id, int at, Component title, int color) {
        public static final Codec<Level> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("id").forGetter(Level::id),
                Codec.INT.fieldOf("at").forGetter(Level::at),
                Codecs.TEXT.fieldOf("title").forGetter(Level::title),
                COLOR.optionalFieldOf("color", 0xE0C080).forGetter(Level::color)
        ).apply(i, Level::new));
    }

    /**
     * What a change here does elsewhere: {@code share} of it is added there. Below zero is a rival, who takes offence at
     * what this one gains (and is not pleased by its losses); above zero is a friend, who shares both.
     */
    public record Tie(ResourceLocation reputation, float share) {
        public static final Codec<Tie> CODEC = RecordCodecBuilder.create(i -> i.group(
                ResourceLocation.CODEC.fieldOf("reputation").forGetter(Tie::reputation),
                Codec.floatRange(-10, 10).fieldOf("share").forGetter(Tie::share)
        ).apply(i, Tie::new));

        /** What reaches the other end of a change of {@code amount}. */
        public int of(int amount) {
            return share < 0 && amount < 0 ? 0 : Math.round(amount * share);
        }
    }

    public static final ResourceLocation DEFAULT_ICON = ResourceLocation.withDefaultNamespace("emerald");

    /** The levels a file that names none gets. */
    public static final List<Level> DEFAULT_LEVELS = List.of(
            level("hostile", -1000, 0xD9534F), level("wary", -300, 0xE09A5A), level("neutral", -50, 0xC8C0B0),
            level("known", 150, 0xBFD48A), level("trusted", 450, 0x7FC97F), level("honored", 800, 0xFFC94A));

    private static Level level(String id, int at, int color) {
        return new Level(id, at, Component.translatable("npcs_ld.reputation.level." + id), color);
    }

    public static final Codec<Reputation> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codecs.TEXT.fieldOf("title").forGetter(Reputation::title),
            Codecs.TEXT.optionalFieldOf("description", Component.empty()).forGetter(Reputation::description),
            ResourceLocation.CODEC.optionalFieldOf("icon", DEFAULT_ICON).forGetter(Reputation::icon),
            Codec.INT.optionalFieldOf("min", -1000).forGetter(Reputation::min),
            Codec.INT.optionalFieldOf("max", 1000).forGetter(Reputation::max),
            Codec.INT.optionalFieldOf("start", 0).forGetter(Reputation::start),
            Level.CODEC.listOf().optionalFieldOf("levels", DEFAULT_LEVELS).forGetter(Reputation::levels),
            Tie.CODEC.listOf().optionalFieldOf("ties", List.of()).forGetter(Reputation::ties),
            Show.CODEC.optionalFieldOf("show", Show.KNOWN).forGetter(Reputation::show),
            Codec.BOOL.optionalFieldOf("numbers", true).forGetter(Reputation::numbers)
    ).apply(i, Reputation::new));

    public Reputation {
        levels = levels.stream().sorted(java.util.Comparator.comparingInt(Level::at)).toList();
        ties = List.copyOf(ties);
    }

    public static Reputation titled(Component title) {
        return new Reputation(title, Component.empty(), DEFAULT_ICON, -1000, 1000, 0, DEFAULT_LEVELS, List.of(), Show.KNOWN, true);
    }

    public Reputation withTitle(Component v) { return new Reputation(v, description, icon, min, max, start, levels, ties, show, numbers); }
    public Reputation withDescription(Component v) { return new Reputation(title, v, icon, min, max, start, levels, ties, show, numbers); }
    public Reputation withIcon(ResourceLocation v) { return new Reputation(title, description, v, min, max, start, levels, ties, show, numbers); }
    public Reputation withRange(int min, int max, int start) { return new Reputation(title, description, icon, min, max, start, levels, ties, show, numbers); }
    public Reputation withLevels(List<Level> v) { return new Reputation(title, description, icon, min, max, start, v, ties, show, numbers); }
    public Reputation withTies(List<Tie> v) { return new Reputation(title, description, icon, min, max, start, levels, v, show, numbers); }
    public Reputation withShow(Show v) { return new Reputation(title, description, icon, min, max, start, levels, ties, v, numbers); }
    public Reputation withNumbers(boolean v) { return new Reputation(title, description, icon, min, max, start, levels, ties, show, v); }

    public int clamp(long points) {
        return (int) Math.max(Math.min(min, max), Math.min(Math.max(min, max), points));
    }

    /** The place in {@link #levels} of a player with this many points; -1 when there are no levels at all. */
    public int levelIndex(int points) {
        int at = levels.isEmpty() ? -1 : 0; // below the first one is still the first one
        for (int i = 0; i < levels.size(); i++) if (points >= levels.get(i).at()) at = i;
        return at;
    }

    public Optional<Level> level(String id) {
        return levels.stream().filter(l -> l.id().equals(id)).findFirst();
    }

    public ItemStack iconStack() {
        return BuiltInRegistries.ITEM.getOptional(icon).map(ItemStack::new).orElse(ItemStack.EMPTY);
    }

    /** What is wrong with the file, in the words of the dialog checker; nothing here stops it from loading. */
    public List<String> problems(ResourceLocation self, Set<ResourceLocation> known) {
        List<String> out = new ArrayList<>();
        if (title.getString().isBlank()) out.add("title is empty: players would not know whose reputation this is");
        if (min >= max) out.add("min (" + min + ") must be below max (" + max + ")");
        else if (start < min || start > max) out.add("start (" + start + ") is outside " + min + ".." + max);
        if (levels.isEmpty()) out.add("levels is empty: leave it out to get the usual six, or name at least one");
        Set<String> ids = new HashSet<>();
        Set<Integer> starts = new HashSet<>();
        for (Level l : levels) {
            if (!l.id().matches("[a-z0-9_]+")) out.add("level id '" + l.id() + "' may hold only a-z, 0-9 and _");
            if (!ids.add(l.id())) out.add("two levels are called '" + l.id() + "'");
            if (!starts.add(l.at())) out.add("two levels begin at " + l.at());
            if (l.at() > max) out.add("level '" + l.id() + "' begins at " + l.at() + ", above max (" + max + "): nobody can reach it");
        }
        for (Tie t : ties) {
            if (t.reputation().equals(self)) out.add("a tie points at this same reputation");
            else if (!known.contains(t.reputation())) out.add("a tie names an unknown reputation: " + t.reputation());
        }
        return out;
    }
}
