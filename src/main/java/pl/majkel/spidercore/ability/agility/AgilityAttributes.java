package pl.majkel.spidercore.ability.agility;

import java.util.function.Function;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;

/** Owns two transient modifiers and only removes modifiers with their exact keys. */
final class AgilityAttributes {
    static final NamespacedKey MOVEMENT_KEY = new NamespacedKey("spidercore", "agility_movement_speed");
    static final NamespacedKey JUMP_KEY = new NamespacedKey("spidercore", "agility_jump_strength");
    private final Function<Player, AttributeInstance> movement;
    private final Function<Player, AttributeInstance> jump;

    AgilityAttributes() {
        this(player -> player.getAttribute(Attribute.MOVEMENT_SPEED), player -> player.getAttribute(Attribute.JUMP_STRENGTH));
    }

    AgilityAttributes(Function<Player, AttributeInstance> movement, Function<Player, AttributeInstance> jump) {
        this.movement = movement;
        this.jump = jump;
    }

    int reconcile(Player player, AgilityConfig config, boolean allowed) {
        int movementCount = reconcile(movement.apply(player), MOVEMENT_KEY,
                allowed ? config.movementSpeedMultiplier() - 1 : 0);
        // Paper observes the jump after the client predicts it. The synchronized attribute
        // contributes to the native jump calculation, including sprint and Jump Boost.
        int jumpCount = reconcile(jump.apply(player), JUMP_KEY,
                allowed ? config.jumpVelocityMultiplier() - 1 : 0);
        return movementCount + jumpCount;
    }

    void remove(Player player) {
        try {
            reconcile(movement.apply(player), MOVEMENT_KEY, 0);
        } finally {
            reconcile(jump.apply(player), JUMP_KEY, 0);
        }
    }

    private static int reconcile(AttributeInstance instance, NamespacedKey key, double amount) {
        if (instance == null) {
            return 0;
        }
        var operation = AttributeModifier.Operation.MULTIPLY_SCALAR_1;
        var modifier = instance.getModifier(key);
        if (modifier != null && amount != 0 && modifier.getOperation() == operation
                && Double.compare(modifier.getAmount(), amount) == 0) {
            return 1;
        }
        if (modifier != null) {
            instance.removeModifier(key);
        }
        if (amount == 0) {
            return 0;
        }
        instance.addTransientModifier(new AttributeModifier(key, amount, operation));
        return 1;
    }
}
