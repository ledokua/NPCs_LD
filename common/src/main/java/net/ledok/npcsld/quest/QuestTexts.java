package net.ledok.npcsld.quest;

import com.mojang.datafixers.util.Either;
import net.ledok.npcsld.dialog.condition.BiomeCondition;
import net.ledok.npcsld.dialog.condition.BlockBrokenCondition;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.DamageDealtCondition;
import net.ledok.npcsld.dialog.condition.EntityKilledCondition;
import net.ledok.npcsld.dialog.condition.EquipmentCondition;
import net.ledok.npcsld.dialog.condition.HoldCondition;
import net.ledok.npcsld.dialog.condition.ItemCondition;
import net.ledok.npcsld.dialog.condition.ItemUsedCondition;
import net.ledok.npcsld.dialog.condition.KillCondition;
import net.ledok.npcsld.dialog.condition.NearCondition;
import net.ledok.npcsld.dialog.condition.StashCondition;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

import java.util.Optional;

/** The words for an objective whose maker wrote none. Names come from the client's own language. */
public final class QuestTexts {
    private QuestTexts() {}

    /** How the player reads the objective: its own text, or one made up from what it asks. */
    public static Component of(QuestObjective o) {
        return o.text().filter(t -> !t.getString().isBlank()).orElseGet(() -> describe(o.condition()).orElse(Component.translatable("npcs_ld.quest.do")));
    }

    /** Empty for a condition nobody taught us to name: the maker has to write a text then, and the validator says so. */
    public static Optional<Component> describe(Condition c) {
        return Optional.ofNullable(switch (c) {
            case ItemCondition i -> say("bring", items(i));
            case EntityKilledCondition k -> say("kill", entity(k.entity()));
            case KillCondition k -> kill(k);
            case BlockBrokenCondition b -> say("break", block(b.block()));
            case ItemUsedCondition u -> say("use", item(u.item()));
            case DamageDealtCondition d -> say("damage", d.entity().map(QuestTexts::entity).orElse(Component.translatable("npcs_ld.quest.anything")));
            case EquipmentCondition e -> say("wear", item(e.item()));
            case HoldCondition h -> say("hold");
            case StashCondition s -> say("stash", items(new ItemCondition(s.item(), s.count(), s.matchData(), s.data())));
            case NearCondition n -> say("reach");
            case BiomeCondition b when !b.biome().startsWith("#") -> say("reach_biome",
                    Component.translatable("biome." + b.biome().replace(':', '.')));
            default -> null;
        });
    }

    private static Component say(String what, Object... args) {
        return Component.translatable("npcs_ld.quest.do." + what, args);
    }

    private static Component kill(KillCondition k) {
        MutableComponent out = Component.translatable("npcs_ld.quest.do.kill",
                k.entity().map(QuestTexts::entity).orElse(Component.translatable("npcs_ld.quest.anything")));
        k.weapon().ifPresent(w -> out.append(Component.translatable("npcs_ld.quest.do.kill.weapon", item(w))));
        if (k.distance() > 0) out.append(Component.translatable("npcs_ld.quest.do.kill.distance", (int) Math.ceil(k.distance())));
        if (k.time() != KillCondition.Time.ANY) out.append(Component.translatable("npcs_ld.quest.do.kill." + net.ledok.npcsld.util.Codecs.key(k.time())));
        if (k.oneLife()) out.append(Component.translatable("npcs_ld.quest.do.kill.one_life"));
        return out;
    }

    /** "Emerald", or "8 × Emerald". */
    public static Component items(ItemCondition c) {
        Component name = item(c.item());
        return c.count() == 1 ? name : Component.translatable("npcs_ld.quest.items", c.count(), name);
    }

    public static Component item(Either<TagKey<Item>, Holder<Item>> item) {
        return item.map(QuestTexts::tag, h -> h.value().getDescription());
    }

    public static Component entity(Either<TagKey<EntityType<?>>, Holder<EntityType<?>>> entity) {
        return entity.map(QuestTexts::tag, h -> h.value().getDescription());
    }

    private static Component block(Either<TagKey<Block>, Holder<Block>> block) {
        return block.map(QuestTexts::tag, h -> h.value().getName());
    }

    /** Tags have a common translation key ("tag.item.minecraft.planks"); without one, the last word of the id is said. */
    private static Component tag(TagKey<?> tag) {
        String path = tag.location().getPath();
        return Component.translatableWithFallback("tag." + tag.registry().location().getPath() + "." + tag.location().getNamespace()
                + "." + path.replace('/', '.'), path.substring(path.lastIndexOf('/') + 1).replace('_', ' '));
    }
}
