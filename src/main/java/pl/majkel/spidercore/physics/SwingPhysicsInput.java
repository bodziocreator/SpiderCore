package pl.majkel.spidercore.physics;

/** Positions in blocks, velocity in blocks per tick and rope length in blocks. */
public record SwingPhysicsInput(
        Vec3 anchor,
        Vec3 position,
        Vec3 velocity,
        double ropeLength,
        PhysicsConfig config
) {
}
