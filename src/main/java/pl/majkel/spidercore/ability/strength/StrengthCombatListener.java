package pl.majkel.spidercore.ability.strength;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;

final class StrengthCombatListener implements Listener {
    private final Supplier<StrengthConfig> settings;
    private final BooleanSupplier pvpEnabled;
    private final Predicate<Player> active;
    private final IntSupplier serverTick;
    private final StrengthKnockbackService knockback = new StrengthKnockbackService();
    private final Set<EntityDamageByEntityEvent> amplified = Collections.newSetFromMap(new IdentityHashMap<>());
    private int tick;
    private long combatNanos;

    StrengthCombatListener(Supplier<StrengthConfig> settings, BooleanSupplier pvpEnabled, Predicate<Player> active,
                           IntSupplier serverTick) {
        this.settings = settings;
        this.pvpEnabled = pvpEnabled;
        this.active = active;
        this.serverTick = serverTick;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMeleeDamage(EntityDamageByEntityEvent event) {
        long start = System.nanoTime();
        try {
            if (event.isCancelled() || !(event.getDamager() instanceof Player attacker)
                    || !isDirectMelee(event, attacker) || !canStrengthen(attacker, event.getEntity())) {
                return;
            }
            double multiplier = settings.get().damageMultiplier();
            double damage = event.getDamage();
            double adjusted = damage * multiplier;
            if (multiplier != 1 && damage > 0 && Double.isFinite(adjusted)) {
                advanceTick();
                if (amplified.add(event)) {
                    event.setDamage(adjusted);
                }
            }
        } finally {
            combatNanos += System.nanoTime() - start;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void observeMeleeDamage(EntityDamageByEntityEvent event) {
        long start = System.nanoTime();
        try {
            if (event.getDamager() instanceof Player attacker && isDirectMelee(event, attacker)) {
                advanceTick();
                if (!event.isCancelled() && event.getDamage() > 0 && canStrengthen(attacker, event.getEntity())
                        && settings.get().knockbackMultiplier() != 1) {
                    knockback.authorize(attacker, event);
                } else {
                    knockback.forget(attacker, event.getEntity());
                }
            }
        } finally {
            combatNanos += System.nanoTime() - start;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onKnockback(EntityPushedByEntityAttackEvent event) {
        long start = System.nanoTime();
        try {
            if (event.isCancelled() || !(event.getPushedBy() instanceof Player attacker)
                    || !canStrengthen(attacker, event.getEntity())) {
                return;
            }
            advanceTick();
            knockback.apply(event, attacker, settings.get().knockbackMultiplier());
        } finally {
            combatNanos += System.nanoTime() - start;
        }
    }

    private boolean canStrengthen(Player attacker, Entity target) {
        return target instanceof LivingEntity && !(target instanceof ArmorStand) && target != attacker
                && settings.get().enabled() && active.test(attacker)
                && (!(target instanceof Player defender)
                    || (pvpEnabled.getAsBoolean() && attacker.getWorld().equals(defender.getWorld())
                        && defender.getWorld().getPVP()));
    }

    private static boolean isDirectMelee(EntityDamageByEntityEvent event, Player attacker) {
        if (event.getCause() != DamageCause.ENTITY_ATTACK) {
            return false;
        }
        var source = event.getDamageSource();
        return attacker.equals(source.getDirectEntity()) && attacker.equals(source.getCausingEntity());
    }

    private void advanceTick() {
        int now = serverTick.getAsInt();
        if (now != tick) {
            clearTick();
            tick = now;
        }
    }

    private void clearTick() {
        if (!amplified.isEmpty()) {
            amplified.clear();
        }
        knockback.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTickEnd(ServerTickEndEvent event) {
        clearTick();
    }

    void clear() {
        clearTick();
        combatNanos = 0;
    }

    long drainCombatNanos() {
        long elapsed = combatNanos;
        combatNanos = 0;
        return elapsed;
    }
}
