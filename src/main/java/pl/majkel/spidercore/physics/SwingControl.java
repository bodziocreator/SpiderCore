package pl.majkel.spidercore.physics;

/** Tangent-plane controls, applied before the unilateral constraint. */
public final class SwingControl {
    private static final double EPS = 1e-7;
    private static final Vec3 UP = new Vec3(0, 1, 0);

    public record Tuning(double pump, double curve, double brake, double turnDegrees, double reel,
                         double launchForward, double launchUp, double launchLimit, int launchCooldown) {}

    private SwingControl() {}

    private static Vec3 unit(Vec3 v) {
        double length = v.length();
        return length > EPS && Double.isFinite(length) ? v.multiply(1 / length) : Vec3.ZERO;
    }

    private static Vec3 tangent(Vec3 v, Vec3 n) {
        return v.subtract(n.multiply(v.dot(n)));
    }

    private static Vec3 cross(Vec3 a, Vec3 b) {
        return new Vec3(a.y()*b.z()-a.z()*b.y(), a.z()*b.x()-a.x()*b.z(), a.x()*b.y()-a.y()*b.x());
    }

    public static Vec3 steer(Vec3 velocity, Vec3 offset, Vec3 look, Vec3 right, int forward, int side,
                             boolean transfer, double rope, PhysicsConfig physics, Tuning c) {
        Vec3 n = unit(offset);
        if (n == Vec3.ZERO || !look.isFinite() || !right.isFinite() || !Double.isFinite(velocity.length())) {
            return velocity;
        }
        double radial = velocity.dot(n);
        Vec3 t = tangent(velocity, n);
        double speed = t.length();
        Vec3 heading = unit(t);
        // Rotate at most 18 degrees out of the outward component, once per attachment.
        if (transfer && radial > 0 && speed > EPS && offset.length() >= rope - physics.constraintTolerance()) {
            double angle = Math.min(Math.toRadians(18), Math.atan2(radial, speed) * .5);
            double retained = radial * Math.cos(angle) - speed * Math.sin(angle);
            speed = speed * Math.cos(angle) + radial * Math.sin(angle);
            radial = Math.max(0, retained);
        } else if (forward == 0 && side == 0) {
            return velocity;
        }
        double scale = 1 / Math.max(1, Math.hypot(forward, side));
        Vec3 camera = unit(tangent(look, n));
        if (camera == Vec3.ZERO) camera = unit(tangent(cross(UP, right), n));
        if (camera == Vec3.ZERO) camera = unit(tangent(UP, n));
        if (speed <= EPS && forward > 0) heading = camera;
        if (side != 0 && heading != Vec3.ZERO) {
            Vec3 lateral = unit(tangent(right, n));
            Vec3 perpendicular = cross(n, heading);
            double sign = perpendicular.dot(lateral);
            if (Math.abs(sign) < EPS && lateral.dot(heading) < 0) sign = perpendicular.dot(camera);
            if (Math.abs(sign) > EPS) {
                double angle = Math.min(Math.acos(Math.clamp(side * lateral.dot(heading), -1d, 1d)),
                        Math.toRadians(c.turnDegrees()) * scale) * Math.signum(sign) * side;
                heading = unit(heading.multiply(Math.cos(angle)).add(perpendicular.multiply(Math.sin(angle))));
            }
        }
        if (forward > 0) {
            double headroom = Math.max(0, 1 - Math.pow(Math.min(1, velocity.length()/physics.maxSpeed()), c.curve()));
            double gain = c.pump() * scale * headroom;
            // Blend into existing travel. Looking backwards cannot instantly reverse the arc.
            Vec3 push = unit(heading.multiply(.65).add(camera.multiply(.35)));
            Vec3 accelerated = heading.multiply(speed).add(push.multiply(gain));
            heading = unit(accelerated);
            speed = accelerated.length();
        } else if (forward < 0) {
            speed = Math.max(0, speed - c.brake() * scale);
        }
        return heading.multiply(speed).add(n.multiply(radial));
    }

    public static Vec3 launch(Vec3 v, Vec3 offset, Vec3 look, Tuning c) {
        Vec3 n = unit(offset);
        Vec3 planar = unit(new Vec3(v.x(), 0, v.z()));
        Vec3 facing = unit(new Vec3(look.x(), 0, look.z()));
        Vec3 forward = unit(planar.multiply(.7).add(facing.multiply(.3)));
        double timing = Math.clamp(.75 + .25 * tangent(v, n).y(), .35, 1d);
        return v.add(forward.multiply(c.launchForward() * timing))
                .add(UP.multiply(c.launchUp() * timing)).limitLength(c.launchLimit());
    }
}
