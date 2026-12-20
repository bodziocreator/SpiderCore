package pl.majkel.spidercore.web.bind;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

final class WebBindSession {
    private static final NamespacedKey AI_RESTORE_MARKER = new NamespacedKey("spidercore", "web_bind_restore_ai");
    private static final byte RESTORE_AI = 1;

    private final UUID ownerId;
    private final UUID targetId;
    private final UUID worldId;
    private final LivingEntity target;
    private final int startTick;
    private final int expiresAt;
    private final WebPinAnchor pin;
    private final boolean originalAi;
    private final PlayerMotionLock motionLock;

    WebBindSession(UUID ownerId, LivingEntity target, int tick, int durationTicks, WebPinAnchor pin) {
        this.ownerId = ownerId;
        this.targetId = target.getUniqueId();
        this.worldId = target.getWorld().getUID();
        this.target = target;
        this.startTick = tick;
        this.expiresAt = tick + durationTicks;
        this.pin = pin;
        this.originalAi = !(target instanceof Player) && target.hasAI();
        this.motionLock = target instanceof Player player ? new PlayerMotionLock(player) : null;
    }

    UUID ownerId() {
        return ownerId;
    }

    UUID targetId() {
        return targetId;
    }

    UUID worldId() {
        return worldId;
    }

    LivingEntity target() {
        return target;
    }

    int startTick() {
        return startTick;
    }

    int expiresAt() {
        return expiresAt;
    }

    WebPinAnchor pin() {
        return pin;
    }

    boolean expired(int tick) {
        return tick - expiresAt >= 0;
    }

    boolean apply() {
        if (motionLock != null) {
            return motionLock.apply();
        }
        if (originalAi) {
            // Mark before changing AI so a save cannot retain the lock without the recovery marker.
            target.getPersistentDataContainer().set(AI_RESTORE_MARKER, PersistentDataType.BYTE, RESTORE_AI);
            target.setAI(false);
        }
        return !target.hasAI();
    }

    boolean stillRestrained() {
        return motionLock == null ? !target.hasAI() : motionLock.stillRestrained();
    }

    void restore() {
        if (motionLock != null) {
            motionLock.restore();
        } else if (originalAi) {
            recover(target);
        }
    }

    static boolean recover(LivingEntity target) {
        if (target instanceof Player) {
            return false;
        }
        var data = target.getPersistentDataContainer();
        Byte marker = data.get(AI_RESTORE_MARKER, PersistentDataType.BYTE);
        if (marker == null || marker != RESTORE_AI) {
            return false;
        }
        if (!target.hasAI()) {
            target.setAI(true);
        }
        data.remove(AI_RESTORE_MARKER);
        return true;
    }

    private static final class PlayerMotionLock {
        private final Player player;
        private final AttributeModifier limiter = new AttributeModifier(
                new NamespacedKey("spidercore", "web_bind/" + UUID.randomUUID()), -1,
                AttributeModifier.Operation.MULTIPLY_SCALAR_1);
        private final List<AttributeInstance> modified = new ArrayList<>(2);

        private PlayerMotionLock(Player player) {
            this.player = player;
        }

        private boolean apply() {
            AttributeInstance movement = player.getAttribute(Attribute.MOVEMENT_SPEED);
            if (movement == null) {
                return false;
            }
            add(movement);
            AttributeInstance jump = player.getAttribute(Attribute.JUMP_STRENGTH);
            if (jump != null) {
                add(jump);
            }
            return true;
        }

        private void add(AttributeInstance attribute) {
            modified.add(attribute);
            attribute.addTransientModifier(limiter);
        }

        private boolean stillRestrained() {
            return modified.stream().allMatch(attribute -> attribute.getModifier(limiter.getKey()) != null);
        }

        private void restore() {
            RuntimeException first = null;
            for (AttributeInstance attribute : modified) {
                try {
                    if (attribute.getModifier(limiter.getKey()) != null) {
                        attribute.removeModifier(limiter.getKey());
                    }
                } catch (RuntimeException failure) {
                    if (first == null) {
                        first = failure;
                    } else {
                        first.addSuppressed(failure);
                    }
                }
            }
            modified.clear();
            if (first != null) {
                throw first;
            }
        }
    }
}
