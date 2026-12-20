package pl.majkel.spidercore.web.zip;

import pl.majkel.spidercore.config.Settings;
import pl.majkel.spidercore.physics.Vec3;

final class PointLaunchPhysics {
    private PointLaunchPhysics() {}

    static boolean window(Vec3 remaining, Vec3 motion, Settings.Point cfg) {
        double distance = remaining.length();
        if (!Double.isFinite(distance) || distance < .001 || distance > cfg.distance()) return false;
        double closing = motion.dot(remaining) / distance;
        return closing > .025 && distance <= closing * cfg.window();
    }

    static Vec3 launch(Vec3 motion, Vec3 look, Vec3 inward, Vec3 toRoof, Settings.Point cfg) {
        if (!motion.isFinite() || !look.isFinite() || !toRoof.isFinite()) return Vec3.ZERO;
        Vec3 side = new Vec3(-inward.z(), 0, inward.x());
        double depth = toRoof.dot(inward);
        if (depth <= .45) return Vec3.ZERO;
        double retained = Math.max(0, motion.dot(inward)) * cfg.retention();
        // Redirect part of the closing momentum up when the feet are below the roof.
        double angle = Math.atan2(Math.max(0, toRoof.y()), Math.max(.2, depth - .75));
        double lateral = motion.dot(side) * cfg.retention()
                + cfg.forward() * (.25 * look.dot(side) + .25 * Math.clamp(toRoof.dot(side), -1d, 1d));
        double forward = retained * Math.cos(angle) + cfg.forward() * (.8 + .2 * look.dot(inward));
        double up = motion.y() * cfg.retention() + cfg.up() + retained * Math.sin(angle);
        Vec3 v = inward.multiply(forward).add(side.multiply(lateral)).add(new Vec3(0, up, 0));
        double speed = v.length();
        if (!Double.isFinite(speed)) return Vec3.ZERO;
        return speed > cfg.limit() ? v.multiply(cfg.limit() / speed) : v;
    }
}
