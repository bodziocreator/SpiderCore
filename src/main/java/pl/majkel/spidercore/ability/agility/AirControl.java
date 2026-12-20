package pl.majkel.spidercore.ability.agility;

import org.bukkit.Input;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import pl.majkel.spidercore.movement.MovementModeManager;
import pl.majkel.spidercore.movement.MovementModeManager.Mode;

/** Adds bounded horizontal steering with no change to vertical velocity. */
final class AirControl {
    static final double MAX_HORIZONTAL_SPEED = .60;

    private AirControl() {
    }

    @SuppressWarnings("deprecation")
    static void update(Player player, AgilityConfig cfg, MovementModeManager ownership, boolean previouslyControlled) {
        var input = ownership.input();
        if (previouslyControlled || ownership.mode(player.getUniqueId()) != Mode.IDLE
                || player.isOnGround() || player.isClimbing() || !player.hasGravity()
                || input.protectedImpulse(player)) {
            return;
        }
        var frame = input.take(player);
        Vector current = player.getVelocity();
        var observed = input.airStep(player);
        // A server-side zero while the client is travelling is not a request to stop falling.
        if (observed != null && Math.hypot(current.getX(), current.getZ()) < .000125) {
            current.setX(observed.x()).setZ(observed.z());
        }
        if (Math.abs(current.getY()) < .000125) {
            if (observed == null || Math.abs(observed.y()) < .000125) return;
            current.setY(observed.y());
        }
        Vector next = cfg.airControlEnabled()
                ? steer(current, frame.keys(), player.getYaw(), cfg.airControlStrength(), cfg.turnDegrees())
                : current;
        if (frame.shiftAction() && current.getY() < -.025 && current.getY() > -cfg.diveMaxFallSpeed()
                && cfg.diveAcceleration() > 0) {
            double y = Math.max(-cfg.diveMaxFallSpeed(), current.getY() - cfg.diveAcceleration());
            next = next.clone().setY(y);
        }
        if (next != current && current.distanceSquared(next) >= 1.0 / (8000 * 8000)) {
            player.setVelocity(next);
        }
    }

    static Vector steer(Vector current, Input input, float yaw, double strength) {
        return steer(current, input, yaw, strength, 2);
    }

    private static Vector steer(Vector current, Input input, float yaw, double strength, double maxDegrees) {
        int forward = axis(input.isForward(), input.isBackward());
        int right = axis(input.isRight(), input.isLeft());
        double length = Math.hypot(forward, right);
        double speed = Math.hypot(current.getX(), current.getZ());
        if (length == 0 || strength <= 0 || !Float.isFinite(yaw)
                || !Double.isFinite(current.getY()) || !Double.isFinite(speed)) return current;
        double angle = Math.toRadians(yaw);
        double dx = (-Math.sin(angle) * forward - Math.cos(angle) * right) / length;
        double dz = (Math.cos(angle) * forward - Math.sin(angle) * right) / length;
        double x = current.getX(), z = current.getZ();
        double ratio = Math.min(1, speed / MAX_HORIZONTAL_SPEED);
        double gain = strength * (1 - ratio * ratio);
        if (speed < .12) return new Vector(x + dx * gain, current.getY(), z + dz * gain);

        double error = Math.atan2(x * dz - z * dx, x * dx + z * dz);
        double limit = Math.toRadians(maxDegrees) + Math.atan2(gain, speed);
        double turn = Math.clamp(error, -limit, limit);
        double scale = 1 + gain * Math.max(0, Math.cos(error)) / speed;
        return new Vector((x * Math.cos(turn) - z * Math.sin(turn)) * scale, current.getY(),
                (z * Math.cos(turn) + x * Math.sin(turn)) * scale);
    }

    private static int axis(boolean positive, boolean negative) {
        return (positive ? 1 : 0) - (negative ? 1 : 0);
    }
}
