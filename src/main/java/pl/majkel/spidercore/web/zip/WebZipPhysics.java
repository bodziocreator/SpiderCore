package pl.majkel.spidercore.web.zip;

import pl.majkel.spidercore.physics.Vec3;

/** Bounded velocity steering in blocks and ticks. Native movement integrates the returned velocity. */
public final class WebZipPhysics {
    private static final double EPSILON = 1.0e-9;
    private static final Result INVALID = new Result(Vec3.ZERO, 0, Phase.INVALID);

    public enum Phase {
        ACCELERATING, CRUISING, BRAKING, ARRIVED, INVALID
    }

    public record Result(Vec3 velocity, double distance, Phase phase) {}

    public Result step(Vec3 position, Vec3 velocity, Vec3 destination, WebZipConfig config, double deltaTicks) {
        return step(position, velocity, destination, config, deltaTicks, 0);
    }

    /**
     * Reserves braking distance for estimated native downward acceleration.
     * The estimate does not alter the applied velocity or integrate gravity.
     */
    public Result step(Vec3 position, Vec3 velocity, Vec3 destination, WebZipConfig config, double deltaTicks,
                       double estimatedDownwardAcceleration) {
        if (config == null || !Vec3.finite(position) || !Vec3.finite(velocity) || !Vec3.finite(destination)
                || !Double.isFinite(deltaTicks) || deltaTicks <= 0
                || !Double.isFinite(estimatedDownwardAcceleration) || estimatedDownwardAcceleration < 0) {
            return INVALID;
        }
        Vec3 offset = destination.subtract(position);
        double distance = offset.length();
        double speed = velocity.length();
        if (!Double.isFinite(distance) || !Double.isFinite(speed)) {
            return INVALID;
        }
        if (distance <= config.arrivalRadius() && speed <= config.arrivalSpeed()) {
            return new Result(velocity, distance, Phase.ARRIVED);
        }

        // Aim to settle inside the arrival radius while leaving space for the next native step.
        double remaining = Math.max(0, distance - 0.5 * config.arrivalRadius());
        double effectiveDeceleration = config.maxDeceleration();
        if (distance > EPSILON && offset.y() < 0 && estimatedDownwardAcceleration > 0) {
            double downwardAlongPath = (-offset.y() / distance) * estimatedDownwardAcceleration;
            effectiveDeceleration = Math.max(0.25 * effectiveDeceleration, effectiveDeceleration - downwardAlongPath);
        }
        double stoppingSpeed = stoppingSpeed(remaining, effectiveDeceleration, deltaTicks);
        if (!Double.isFinite(stoppingSpeed)) {
            return INVALID;
        }
        double goalSpeed = Math.min(config.maxSpeed(), stoppingSpeed);
        Vec3 desired = distance > EPSILON ? offset.multiply(goalSpeed / distance) : Vec3.ZERO;
        Vec3 correction = desired.subtract(velocity);
        double correctionLength = correction.length();
        boolean slowing = velocity.dot(correction) < 0;
        double accelerationBudget = config.maxAcceleration() * deltaTicks;
        double brakingBudget = config.maxDeceleration() * deltaTicks;
        if (!Double.isFinite(correctionLength) || !Double.isFinite(accelerationBudget)
                || !Double.isFinite(brakingBudget)) {
            return INVALID;
        }

        // Interpolate toward the desired vector. This keeps the cap for in-range input
        // and lets inherited over-cap momentum decay without an abrupt clamp.
        Vec3 next = steer(velocity, desired, correction, correctionLength, slowing ? brakingBudget : accelerationBudget);
        double nextSpeed = next.length();
        if (slowing && brakingBudget > accelerationBudget && nextSpeed > speed) {
            // Turning can point partly against the input while still increasing its norm.
            next = steer(velocity, desired, correction, correctionLength, accelerationBudget);
            nextSpeed = next.length();
        }
        if (!Double.isFinite(nextSpeed)) {
            return INVALID;
        }
        // Preserve lateral momentum while reserving enough of the correction for braking.
        if (distance > EPSILON) {
            Vec3 axis = offset.multiply(1 / distance);
            double closing = velocity.dot(axis);
            if (closing > stoppingSpeed && next.dot(axis) > stoppingSpeed) {
                double brake = Math.min(brakingBudget, closing - stoppingSpeed);
                Vec3 lateral = correction.subtract(axis.multiply(correction.dot(axis)));
                double budget = Math.min(accelerationBudget,
                        Math.sqrt(Math.max(0, brakingBudget * brakingBudget - brake * brake)));
                double length = lateral.length();
                if (length > budget) lateral = lateral.multiply(budget / length);
                next = velocity.subtract(axis.multiply(brake)).add(lateral);
                nextSpeed = next.length();
                if (!Vec3.finite(next) || !Double.isFinite(nextSpeed)) return INVALID;
            }
        }
        Phase phase = Phase.ACCELERATING;
        if (nextSpeed < speed && (stoppingSpeed < config.maxSpeed() || speed > config.maxSpeed())) {
            phase = Phase.BRAKING;
        } else if (goalSpeed == config.maxSpeed() && nextSpeed >= goalSpeed - EPSILON) {
            phase = Phase.CRUISING;
        }
        return new Result(next, distance, phase);
    }

    private static Vec3 steer(Vec3 velocity, Vec3 desired, Vec3 correction, double correctionLength, double budget) {
        return correctionLength <= budget ? desired : velocity.add(correction.multiply(budget / correctionLength));
    }

    static double stoppingSpeed(double distance, double deceleration, double deltaTicks) {
        if (distance == 0) {
            return 0;
        }
        // Solve distance = v² / (2a) + v * deltaTicks / 2 for v,
        // allowing for discrete movement and preventing a single step past the target.
        double continuous = Math.sqrt(2 * deceleration * distance);
        double halfStep = deceleration * deltaTicks * 0.5;
        double discrete = continuous * (continuous / (Math.hypot(continuous, halfStep) + halfStep));
        return Math.min(discrete, distance / deltaTicks);
    }
}
