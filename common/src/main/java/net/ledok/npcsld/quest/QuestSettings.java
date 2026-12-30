package net.ledok.npcsld.quest;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.node.QuestStartNode;
import net.ledok.npcsld.util.LocalFiles;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * The server's own say over quests and reputation, in {@code config/npcs_ld/quests.json}: every mechanic can be switched
 * off for everybody without touching a single dialog. A key left out keeps its usual value.
 *
 * @param quests       off: quests can't be taken and nothing in them moves; what players have is kept
 * @param reputation   off: nobody's regard changes and the journal has no page for it
 * @param rules        which of the quests' own rules are heeded
 * @param shown        what players are told
 * @param npcVisibility heed the NPCs' {@code visible_when}; off, everybody sees every NPC
 * @param shareKills   players this near the killer are credited with the kill too, in blocks; 0 = each for themselves
 */
public record QuestSettings(boolean quests, boolean reputation, Rules rules, Shown shown, boolean npcVisibility, int shareKills) {

    /**
     * @param ties        friends and rivals hear of a change
     * @param timeLimits  deadlines run
     * @param failOnDeath a death can fail a quest
     * @param closes      quests close one another
     * @param repeats     a completed quest may be taken again when its file says so
     */
    public record Rules(boolean ties, boolean timeLimits, boolean failOnDeath, boolean closes, boolean repeats) {
        static final Codec<Rules> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.BOOL.optionalFieldOf("ties", true).forGetter(Rules::ties),
                Codec.BOOL.optionalFieldOf("time_limits", true).forGetter(Rules::timeLimits),
                Codec.BOOL.optionalFieldOf("fail_on_death", true).forGetter(Rules::failOnDeath),
                Codec.BOOL.optionalFieldOf("closes", true).forGetter(Rules::closes),
                Codec.BOOL.optionalFieldOf("repeats", true).forGetter(Rules::repeats)
        ).apply(i, Rules::new));
        public static final Rules ALL = new Rules(true, true, true, true, true);
    }

    /**
     * @param journal      quests made in dialogs appear in the journal, in the list on the screen and over NPCs
     * @param available    quests not taken yet are among them, with a "!" over whoever gives them
     * @param failed       failed quests are kept in the journal
     * @param recipients   whom a quest can be handed to
     * @param consequences set, it takes the place of what each quest says
     * @param optionHints  the consequences are written beside the answers in a conversation too
     * @param notices      a change of reputation, a quest completed or failed is announced on the screen
     * @param distances    where NPCs stand; off, players find them by themselves
     * @param map          how much of the way ahead the journal's map tells
     */
    public record Shown(boolean journal, boolean available, boolean failed, boolean recipients,
                        Optional<QuestStartNode.Consequences> consequences, boolean optionHints, boolean notices, boolean distances, Ahead map) {
        static final Codec<Shown> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.BOOL.optionalFieldOf("journal", true).forGetter(Shown::journal),
                Codec.BOOL.optionalFieldOf("available", true).forGetter(Shown::available),
                Codec.BOOL.optionalFieldOf("failed", true).forGetter(Shown::failed),
                Codec.BOOL.optionalFieldOf("recipients", true).forGetter(Shown::recipients),
                QuestStartNode.Consequences.CODEC.optionalFieldOf("consequences").forGetter(Shown::consequences),
                Codec.BOOL.optionalFieldOf("option_hints", true).forGetter(Shown::optionHints),
                Codec.BOOL.optionalFieldOf("notices", true).forGetter(Shown::notices),
                Codec.BOOL.optionalFieldOf("distances", true).forGetter(Shown::distances),
                Ahead.CODEC.optionalFieldOf("map", Ahead.NEXT).forGetter(Shown::map)
        ).apply(i, Shown::new));
        public static final Shown ALL = new Shown(true, true, true, true, Optional.empty(), true, true, true, Ahead.NEXT);
    }

    /** What the journal's map shows of quests the player has not come to. The map is there once quests come after one another. */
    public enum Ahead {
        /** No map. */
        OFF,
        /** Only the quests the journal has anyway. */
        KNOWN,
        /** Those right after them too, without their names. */
        NEXT,
        /** Every quest, by its name. */
        ALL;

        public static final Codec<Ahead> CODEC = net.ledok.npcsld.util.Codecs.lowercaseEnum(Ahead.class);
    }

    public static final MapCodec<QuestSettings> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.BOOL.optionalFieldOf("quests", true).forGetter(QuestSettings::quests),
            Codec.BOOL.optionalFieldOf("reputation", true).forGetter(QuestSettings::reputation),
            Rules.CODEC.optionalFieldOf("rules", Rules.ALL).forGetter(QuestSettings::rules),
            Shown.CODEC.optionalFieldOf("shown", Shown.ALL).forGetter(QuestSettings::shown),
            Codec.BOOL.optionalFieldOf("npc_visibility", true).forGetter(QuestSettings::npcVisibility),
            Codec.intRange(0, 256).optionalFieldOf("share_kills", 0).forGetter(QuestSettings::shareKills)
    ).apply(i, QuestSettings::new));
    public static final Codec<QuestSettings> CODEC = MAP_CODEC.codec();

    public static final QuestSettings DEFAULT = new QuestSettings(true, true, Rules.ALL, Shown.ALL, true, 0);

    // ---------------------------------------------------------------- the ones in force

    /** Nothing moves and nobody loses anything: what a server does that can't read which mechanics it was to leave off. */
    private static final QuestSettings STILL = new QuestSettings(false, false, Rules.ALL, Shown.ALL, true, 0);

    private static QuestSettings current = DEFAULT;
    private static @Nullable Path file;
    /** The current ones were read or set, so they are worth keeping when the file breaks. */
    private static boolean known;
    /** Why the file could not be read, last time; null when it could. */
    private static @Nullable String broken;

    public static QuestSettings get() { return current; }

    /** Loader glue: the server's config folder while a server runs, else null. */
    public static void setLocalPath(@Nullable Path configDir) {
        file = configDir == null ? null : configDir.resolve(NpcsLd.MOD_ID).resolve("quests.json");
        current = DEFAULT;
        known = false;
        broken = null;
    }

    /**
     * Read the file again. Without one the usual settings hold. One that can't be read changes nothing: the settings from
     * before stay, and if there were none yet, quests and reputation stand still until it is put right.
     */
    public static void reload() {
        broken = null;
        if (file == null || !Files.isRegularFile(file)) {
            current = DEFAULT;
            known = file != null;
            return;
        }
        QuestSettings read = LocalFiles.readLenient(file).flatMap(json -> CODEC.parse(JsonOps.INSTANCE, json).resultOrPartial(err -> broken = err).filter(s -> broken == null)).orElse(null);
        if (read != null) {
            current = read;
            known = true;
            return;
        }
        if (broken == null) broken = "not JSON";
        if (!known) current = STILL;
        NpcsLd.LOGGER.error("{} can't be read ({}). {}", file, broken, known ? "The settings from before stay in force" : "Quests and reputation stand still until it is put right");
    }

    /** What is wrong with the file, for whoever runs the server. */
    public static Optional<String> problem() {
        return Optional.ofNullable(broken).map(why -> "config/npcs_ld/quests.json can't be read (" + why + "); "
                + (known ? "the settings from before stay in force" : "quests and reputation stand still until it is put right"));
    }

    /** Take new ones into use and write them down, every key spelled out so the file explains itself. */
    public static void save(QuestSettings settings) throws IOException {
        current = settings;
        known = true;
        if (file == null) return;
        Files.createDirectories(file.getParent());
        if (broken != null && Files.isRegularFile(file)) { // somebody's work, and only a comma may be missing in it
            Path kept = file.resolveSibling("quests.json.broken");
            Files.move(file, kept, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            NpcsLd.LOGGER.warn("The {} that could not be read is kept as {}", file.getFileName(), kept.getFileName());
        }
        broken = null;
        Files.writeString(file, DialogManager.GSON.toJson(full(settings)), StandardCharsets.UTF_8);
    }

    /** With the keys a codec leaves out for having their usual value. */
    public static JsonElement full(QuestSettings s) {
        var o = new com.google.gson.JsonObject();
        o.addProperty("quests", s.quests);
        o.addProperty("reputation", s.reputation);
        var r = new com.google.gson.JsonObject();
        r.addProperty("ties", s.rules.ties);
        r.addProperty("time_limits", s.rules.timeLimits);
        r.addProperty("fail_on_death", s.rules.failOnDeath);
        r.addProperty("closes", s.rules.closes);
        r.addProperty("repeats", s.rules.repeats);
        o.add("rules", r);
        var v = new com.google.gson.JsonObject();
        v.addProperty("journal", s.shown.journal);
        v.addProperty("available", s.shown.available);
        v.addProperty("failed", s.shown.failed);
        v.addProperty("recipients", s.shown.recipients);
        s.shown.consequences.ifPresent(c -> v.addProperty("consequences", net.ledok.npcsld.util.Codecs.key(c)));
        v.addProperty("option_hints", s.shown.optionHints);
        v.addProperty("notices", s.shown.notices);
        v.addProperty("distances", s.shown.distances);
        v.addProperty("map", net.ledok.npcsld.util.Codecs.key(s.shown.map));
        o.add("shown", v);
        o.addProperty("npc_visibility", s.npcVisibility);
        o.addProperty("share_kills", s.shareKills);
        return o;
    }
}
