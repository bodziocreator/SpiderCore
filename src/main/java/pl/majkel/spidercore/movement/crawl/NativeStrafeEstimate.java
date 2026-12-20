package pl.majkel.spidercore.movement.crawl;

import pl.majkel.spidercore.physics.Vec3;

/** Bounded feedback for the lateral motion locally added by a Minecraft client. */
final class NativeStrafeEstimate {
    private Vec3 estimate = Vec3.ZERO;
    private Vec3 command = Vec3.ZERO;
    private Vec3 desired = Vec3.ZERO;
    private double amount;

    Vec3 command(Vec3 target, Vec3 baseline, Vec3 observed, boolean grounded) {
        double maximum = grounded ? .20 : .075;
        double base = baseline.length();
        if (base < 1e-5) {
            estimate = Vec3.ZERO;
            amount = 0;
            command = desired = target;
            return target;
        }
        Vec3 direction = baseline.multiply(1 / base);
        if (baseline.subtract(estimate).length() > .007) {
            amount = Math.min(maximum, base);
        } else if (target.subtract(desired).length() < .015 && target.length() >= .075
                && observed.isFinite() && observed.length() >= .04 && observed.subtract(target).length() < .09) {
            double residual = observed.subtract(command).dot(direction);
            amount += .16 * (Math.clamp(residual, 0, maximum) - amount);
        }
        estimate = baseline;
        desired = target;
        command = target.subtract(direction.multiply(amount));
        return command;
    }

    void reset() {
        estimate = command = desired = Vec3.ZERO;
        amount = 0;
    }
}
