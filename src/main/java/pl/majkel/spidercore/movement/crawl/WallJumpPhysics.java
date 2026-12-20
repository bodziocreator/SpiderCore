package pl.majkel.spidercore.movement.crawl;

import pl.majkel.spidercore.physics.Vec3;

/** Computes the single launch impulse after ownership of movement has been released. */
public final class WallJumpPhysics {
    private static final double RETAINED_MOMENTUM = .6;
    private static final double VERTICAL_WALL_TOLERANCE = 1.0e-9;

    private WallJumpPhysics() {}

    public static Vec3 launch(Vec3 velocity, Vec3 wallNormal, double horizontalImpulse, double verticalImpulse,
                              double maxSpeed) {
        return launch(velocity, wallNormal, horizontalImpulse, verticalImpulse, maxSpeed, RETAINED_MOMENTUM);
    }

    static Vec3 directional(Vec3 velocity, Vec3 normal, WallCrawlConfig.WallJump cfg,
                            pl.majkel.spidercore.config.Settings.Traversal tuning,
                            pl.majkel.spidercore.movement.MovementInput.Frame frame, boolean running) {
        double control = tuning.direction();
        Vec3 right = new Vec3(normal.z(), 0, -normal.x());
        double side = frame.side();
        double gain = running && frame.keys().isSprint() ? 1 + .4 * control : 1;
        double up = cfg.verticalImpulse() * (1 + control * Math.max(0, frame.forward()));
        double lateral = control * (.8 * side + .2 * frame.look().dot(right));
        Vec3 base = launch(velocity, normal, cfg.horizontalImpulse() * gain, up * gain,
                cfg.maxSpeed(), tuning.jumpRetention());
        Vec3 result = base.add(right.multiply(lateral));
        double length = result.length();
        if (!Double.isFinite(length) || result.dot(normal) <= 0) return Vec3.ZERO;
        return length > cfg.maxSpeed() ? result.multiply(cfg.maxSpeed() / length) : result;
    }

    private static Vec3 launch(Vec3 velocity, Vec3 wallNormal, double horizontalImpulse, double verticalImpulse,
                               double maxSpeed, double retention) {
        if (velocity == null || !velocity.isFinite() || !Double.isFinite(velocity.length())
                || wallNormal == null || !wallNormal.isFinite() || Math.abs(wallNormal.y()) > VERTICAL_WALL_TOLERANCE
                || !positive(horizontalImpulse) || !positive(verticalImpulse) || !positive(maxSpeed)) {
            return Vec3.ZERO;
        }
        double normalLength = Math.hypot(wallNormal.x(), wallNormal.z());
        if (!positive(normalLength)) {
            return Vec3.ZERO;
        }
        Vec3 outward = new Vec3(wallNormal.x() / normalLength, 0, wallNormal.z() / normalLength);
        Vec3 tangent = velocity.subtract(outward.multiply(velocity.dot(outward))).multiply(retention);
        double launchY = verticalImpulse + Math.max(-verticalImpulse * .5, tangent.y());
        Vec3 launch = new Vec3(tangent.x(), launchY, tangent.z()).add(outward.multiply(horizontalImpulse));
        double speed = launch.length();
        if (!Double.isFinite(speed)) {
            return Vec3.ZERO;
        }
        return speed > maxSpeed ? launch.multiply(maxSpeed / speed) : launch;
    }

    private static boolean positive(double value) {
        return Double.isFinite(value) && value > 0;
    }
}
