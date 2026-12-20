package pl.majkel.spidercore.ability.strength;

import io.papermc.paper.event.entity.EntityKnockbackEvent.Cause;
import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.util.Vector;

final class StrengthKnockbackService {
    private record Pair(UUID attacker, UUID target) {
        Pair(Player attacker, Entity target) {
            this(attacker.getUniqueId(), target.getUniqueId());
        }
    }

    // Paper can emit a base callback during damage followed by a sprint/enchantment callback.
    private static final int MAX_CALLBACKS = 2;
    private final Map<Pair, Hit> hits = new HashMap<>();

    void authorize(Player attacker, EntityDamageByEntityEvent event) {
        var pair = new Pair(attacker, event.getEntity());
        var current = hits.get(pair);
        if (current == null || current.damage != event) {
            hits.put(pair, new Hit(event));
        }
    }

    void forget(Player attacker, Entity target) {
        hits.remove(new Pair(attacker, target));
    }

    void apply(EntityPushedByEntityAttackEvent event, Player attacker, double multiplier) {
        if (event.getCause() != Cause.ENTITY_ATTACK || multiplier == 1) {
            return;
        }
        Entity target = event.getEntity();
        Hit hit = hits.get(new Pair(attacker, target));
        if (hit == null || hit.damage.isCancelled() || !hit.take(event)) {
            return;
        }
        Vector relative = event.getKnockback();
        Vector velocity = target.getVelocity();
        // In Paper 1.21.6, the horizontal delta already includes -0.5 * current velocity.
        // Undo that term only when recovering the attack impulse to increase. Native vertical motion stays intact.
        double impulseX = relative.getX() + 0.5 * velocity.getX();
        double impulseZ = relative.getZ() + 0.5 * velocity.getZ();
        if (Math.hypot(relative.getX(), relative.getZ()) <= 1e-9
                || Math.hypot(impulseX, impulseZ) <= 1e-9) {
            return;
        }
        double x = relative.getX() + impulseX * (multiplier - 1);
        double z = relative.getZ() + impulseZ * (multiplier - 1);
        if (Double.isFinite(x) && Double.isFinite(relative.getY()) && Double.isFinite(z)) {
            event.setKnockback(new Vector(x, relative.getY(), z));
        }
    }

    void clear() {
        hits.clear();
    }

    private static final class Hit {
        private final EntityDamageByEntityEvent damage;
        private EntityPushedByEntityAttackEvent first;
        private int callbacks;

        private Hit(EntityDamageByEntityEvent damage) {
            this.damage = damage;
        }

        private boolean take(EntityPushedByEntityAttackEvent event) {
            if (event == first || callbacks >= MAX_CALLBACKS) {
                return false;
            }
            if (callbacks++ == 0) {
                first = event;
            }
            return true;
        }
    }
}
