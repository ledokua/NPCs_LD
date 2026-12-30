package net.ledok.npcsld.quest;

import net.ledok.npcsld.dialog.DialogContext;
import net.ledok.npcsld.dialog.condition.Condition;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * A condition that exists only as an objective of a quest: the quest keeps its count, and tells it what happens around the
 * player. Every method is given the count so far and returns the new one. Anywhere but in an objective it never holds.
 */
public interface QuestCounter extends Condition {
    /** The count that is enough. */
    long goal();

    /** By how much the count is divided for the eye: 20 for one kept in ticks and shown in seconds. */
    default int unit() { return 1; }

    /** Looked at every few ticks; {@code ticks} went by since the last time. */
    default long tick(ServerPlayer player, long count, int ticks) { return count; }

    /** The player killed something. */
    default long killed(ServerPlayer player, LivingEntity victim, DamageSource source, long count) { return count; }

    /** The player died. */
    default long died(long count) { return count; }

    /** Another mod, a command or an action said that {@code event} happened {@code times}. */
    default long event(String event, int times, long count) { return count; }

    @Override
    default boolean test(DialogContext ctx) { return false; }
}
