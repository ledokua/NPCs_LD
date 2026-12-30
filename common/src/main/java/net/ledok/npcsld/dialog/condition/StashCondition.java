package net.ledok.npcsld.dialog.condition;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.npcsld.quest.QuestCounter;
import net.ledok.npcsld.quest.QuestItems;
import net.ledok.npcsld.quest.QuestPlaces;
import net.ledok.npcsld.quest.QuestTarget;
import net.ledok.npcsld.quest.QuestTexts;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

import java.util.Optional;

/**
 * Quest objective: leave something in a hiding place. The player crouches at the spot for {@code seconds} with the items on
 * them, and they are gone from the inventory; no container is touched, so land claims have nothing to say about it.
 */
public record StashCondition(QuestTarget at, Either<TagKey<Item>, Holder<Item>> item, int count, boolean matchData,
                             Optional<DataComponentPatch> data, int seconds) implements QuestCounter {
    public static final MapCodec<StashCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            QuestTarget.CODEC.fieldOf("at").forGetter(StashCondition::at),
            ItemCondition.ITEM_OR_TAG.fieldOf("item").forGetter(StashCondition::item),
            Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("count", 1).forGetter(StashCondition::count),
            Codec.BOOL.optionalFieldOf("match_data", false).forGetter(StashCondition::matchData),
            DataComponentPatch.CODEC.optionalFieldOf("data").forGetter(StashCondition::data),
            Codec.intRange(1, 600).optionalFieldOf("seconds", 3).forGetter(StashCondition::seconds)
    ).apply(i, StashCondition::new));

    public String itemString() {
        return item.map(t -> "#" + t.location(), h -> BuiltInRegistries.ITEM.getKey(h.value()).toString());
    }

    private ItemCondition items() { return new ItemCondition(item, count, matchData, data); }

    @Override public ConditionType<?> type() { return ConditionTypes.STASH; }
    @Override public long goal() { return seconds * 20L; }
    @Override public int unit() { return seconds * 20; } // done or not: the seconds are shown while they run

    @Override
    public long tick(ServerPlayer player, long count, int ticks) {
        if (!player.isAlive() || player.isSpectator() || !QuestPlaces.near(player, at)) return 0;
        ItemCondition items = items();
        if (QuestItems.count(player, items) < this.count) {
            player.displayClientMessage(Component.translatable("npcs_ld.quest.stash.missing", QuestTexts.items(items)), true);
            return 0;
        }
        if (!player.isShiftKeyDown()) {
            player.displayClientMessage(Component.translatable("npcs_ld.quest.stash.crouch", QuestTexts.items(items)), true);
            return 0;
        }
        long next = Math.min(goal(), count + ticks);
        if (next >= goal()) {
            QuestItems.take(player, items, this.count);
            player.displayClientMessage(Component.translatable("npcs_ld.quest.stash.done"), true);
        } else {
            player.displayClientMessage(Component.translatable("npcs_ld.quest.stash.hiding", (goal() - next + 19) / 20), true);
        }
        return next;
    }
}
