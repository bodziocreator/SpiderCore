package pl.majkel.spidercore.movement.crawl;

import pl.majkel.spidercore.physics.Vec3;

/** Velocity steering in the surface frame. The caller integrates motion and handles collisions. */
public final class WallCrawlPhysics {
    private static final double EPSILON = 1.0e-9;
    private static final double GAP_TOLERANCE = 0.01;
    private static final double GAP_GAIN = 0.56;
    private static final double NORMAL_DAMPING = 0.30;
    private static final Result INVALID = new Result(Vec3.ZERO, false);

    private WallCrawlPhysics() {}

    public record Input(boolean forward, boolean backward, boolean left, boolean right, boolean sprint, boolean sneak) {
        public static final Input NONE = new Input(false, false, false, false, false, false);
    }

    public record Result(Vec3 velocity, boolean valid) {}

    /**
     * @param gap signed distance from the player's bounding box to the surface, positive outside the wall
     * @param deltaTicks elapsed simulation time, in ticks
     */
    public static Result solve(Vec3 velocity, Vec3 normal, double gap, Input input, WallCrawlConfig config,
                               double deltaTicks) {
        if (!Vec3.finite(normal) || Math.abs(normal.y()) > EPSILON) {
            return INVALID;
        }
        double horizontalLength = Math.hypot(normal.x(), normal.z());
        if (horizontalLength <= EPSILON || !Double.isFinite(horizontalLength)) {
            return INVALID;
        }
        return solve(velocity, SurfaceFrame.wall(new Vec3(normal.x(), 0, normal.z())), gap, input, config, deltaTicks);
    }

    public static Result solve(Vec3 velocity, SurfaceFrame frame, double gap, Input input, WallCrawlConfig config,
                               double deltaTicks) {
        return solve(velocity, frame, gap, input, config, deltaTicks, null, false);
    }

    static Result solve(Vec3 velocity, SurfaceFrame frame, double gap, Input input, WallCrawlConfig config,
                        double deltaTicks, pl.majkel.spidercore.config.Settings.Run run, boolean clearRun) {
        if (input == null || config == null || frame == null || !Vec3.finite(velocity)
                || !Double.isFinite(velocity.length()) || !Double.isFinite(gap)
                || !Double.isFinite(deltaTicks) || deltaTicks <= 0) {
            return INVALID;
        }
        Vec3 outward = frame.normal();
        double normalVelocity = velocity.dot(outward);
        Vec3 tangent = velocity.subtract(outward.multiply(normalVelocity));
        if (!tangent.isFinite()) {
            return INVALID;
        }

        int forward = axis(input.forward(), input.backward());
        int lateral = axis(input.right(), input.left());
        Vec3 intent = frame.tangentUp().multiply(forward).add(frame.tangentRight().multiply(lateral));
        double speed = input.sneak() ? config.sneakSpeed() : input.sprint() ? config.sprintSpeed() : config.normalSpeed();
        boolean fast = run != null && outward.y() == 0;
        if (fast && clearRun && input.sprint() && !input.sneak()) {
            speed = Math.max(speed, run.speed());
        }
        Vec3 goal = intent.multiply(forward != 0 && lateral != 0 ? speed / Math.sqrt(2) : speed);
        Vec3 boundedTangent = fast ? tangent : cap(tangent, config.sprintSpeed());
        Vec3 steering = goal.subtract(boundedTangent);
        double steeringLength = steering.length();
        double acceleration = (fast ? run.acceleration() : config.acceleration()) * deltaTicks;
        double deceleration = (fast ? run.deceleration() : config.deceleration()) * deltaTicks;
        if (!Double.isFinite(steeringLength) || !Double.isFinite(acceleration) || !Double.isFinite(deceleration)) {
            return INVALID;
        }

        boolean braking = steering.dot(boundedTangent) < 0;
        Vec3 nextTangent = approach(boundedTangent, goal, steering, steeringLength, braking ? deceleration : acceleration);
        if (braking && acceleration < deceleration && nextTangent.length() > boundedTangent.length()) {
            nextTangent = approach(boundedTangent, goal, steering, steeringLength, acceleration);
        }
        double nextNormal = adhere(gap - config.surfaceDistance(), normalVelocity, config.maxAdhesionSpeed(), deltaTicks);
        Vec3 next = nextTangent.add(outward.multiply(nextNormal));
        return next.isFinite() ? new Result(next, true) : INVALID;
    }

    private static int axis(boolean positive, boolean negative) {
        return (positive ? 1 : 0) - (negative ? 1 : 0);
    }

    private static Vec3 cap(Vec3 vector, double limit) {
        double length = vector.length();
        if (length <= limit) {
            return vector;
        }
        if (!Double.isFinite(length)) {
            double largest = Math.max(Math.abs(vector.y()), Math.max(Math.abs(vector.x()), Math.abs(vector.z())));
            Vec3 scaled = new Vec3(vector.x() / largest, vector.y() / largest, vector.z() / largest);
            return scaled.multiply(limit / scaled.length());
        }
        return vector.multiply(limit / length);
    }

    private static Vec3 approach(Vec3 current, Vec3 goal, Vec3 difference, double length, double budget) {
        return length <= budget ? goal : current.add(difference.multiply(budget / length));
    }

    private static double adhere(double error, double normalVelocity, double maxSpeed, double deltaTicks) {
        double distance = Math.abs(error);
        if (distance <= GAP_TOLERANCE) {
            return 0;
        }
        double sign = Math.signum(error);
        double remaining = distance / deltaTicks;
        double towardWallTarget = -sign * normalVelocity;
        double requested = GAP_GAIN * remaining - NORMAL_DAMPING * towardWallTarget;
        // A correction may approach the desired gap, but cannot cross it in a single controlled step.
        return -sign * Math.max(0, Math.min(requested, Math.min(maxSpeed, remaining)));
    }
}
