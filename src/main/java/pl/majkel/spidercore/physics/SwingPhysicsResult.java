package pl.majkel.spidercore.physics;

/**
 * An invalid result must not be written to the player. A valid unchanged result needs no velocity write.
 */
public record SwingPhysicsResult(Vec3 velocity, boolean valid, boolean changed) {
    static final SwingPhysicsResult INVALID = new SwingPhysicsResult(Vec3.ZERO, false, false);
}
