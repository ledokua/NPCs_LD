package net.ledok.npcsld.dialog.runtime;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Damage each player has dealt since server start, split by victim entity type — the counter behind the
 * wait_for-only "dealt damage" condition. Loader modules feed it from their damage event (Fabric's
 * AFTER_DAMAGE, NeoForge's LivingDamageEvent.Post) with the damage actually taken, after armor.
 * <p>
 * Stored in tenths of a health point so fractional hits still add up; not persisted — only growth since
 * a wait armed is ever read.
 */
public final class DamageTally {
    /** Per-victim-type totals plus the running total under {@link #ANY}. */
    private static final Map<UUID, Map<String, Long>> TENTHS = new ConcurrentHashMap<>();
    public static final String ANY = "*";

    private DamageTally() {}

    public static void record(ServerPlayer attacker, Entity victim, float amount) {
        long tenths = Math.round(amount * 10);
        if (tenths <= 0 || !net.ledok.npcsld.util.RealPlayers.is(attacker)) return;
        Map<String, Long> m = TENTHS.computeIfAbsent(attacker.getUUID(), u -> new ConcurrentHashMap<>());
        m.merge(ANY, tenths, Long::sum);
        m.merge(BuiltInRegistries.ENTITY_TYPE.getKey(victim.getType()).toString(), tenths, Long::sum);
    }

    /** Tenths of a health point dealt to {@code typeKey} (or overall, for {@link #ANY}). */
    public static long tenths(UUID player, String typeKey) {
        Map<String, Long> m = TENTHS.get(player);
        return m == null ? 0 : m.getOrDefault(typeKey, 0L);
    }

    public static void clear() { TENTHS.clear(); }
}
