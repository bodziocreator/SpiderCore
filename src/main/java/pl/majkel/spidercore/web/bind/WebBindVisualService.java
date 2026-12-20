package pl.majkel.spidercore.web.bind;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.MainHand;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import pl.majkel.spidercore.physics.Vec3;

/** Emits short-lived Web Bind effects from the existing server tick. */
public final class WebBindVisualService {
    private static final Particle.DustOptions STRAND = new Particle.DustOptions(Color.WHITE, 0.62f);
    private static final Particle.DustOptions IMPACT = new Particle.DustOptions(Color.WHITE, 1.1f);
    private static final Particle.DustOptions FADE = new Particle.DustOptions(Color.fromRGB(209, 219, 224), 0.7f);
    private static final int WRAP_POINTS = 10;
    private int remaining;

    public void beginTick(int budget) {
        remaining = Math.max(0, budget);
    }

    boolean canRender() {
        return remaining > 0;
    }

    public int shot(Player shooter, LivingEntity target, Vector hitPoint) {
        if (remaining == 0) {
            return 0;
        }
        Location eyes = shooter.getEyeLocation();
        World world = target.getWorld();
        Vec3 hit = new Vec3(hitPoint.getX(), hitPoint.getY(), hitPoint.getZ());
        if (!world.equals(eyes.getWorld()) || !hit.isFinite()) {
            return 0;
        }

        double yaw = Math.toRadians(eyes.getYaw());
        double side = shooter.getMainHand() == MainHand.LEFT ? -0.29 : 0.29;
        Vec3 wrist = new Vec3(eyes.getX() - Math.cos(yaw) * side - Math.sin(yaw) * 0.25,
                eyes.getY() - 0.42, eyes.getZ() - Math.sin(yaw) * side + Math.cos(yaw) * 0.25);
        return puff(world, hit, 5, 0.09, IMPACT) + line(world, wrist, hit, 0.24, 22);
    }

    public int render(LivingEntity target, WebPinAnchor pin) {
        if (remaining == 0) {
            return 0;
        }
        World world = target.getWorld();
        BoundingBox box = target.getBoundingBox();
        int emitted = wrap(world, box, 0.39, 1) + wrap(world, box, 0.65, -1);
        if (remaining > 0 && pin != null && world.getUID().equals(pin.worldId())) {
            Vec3 center = atHeight(box, 0.5);
            var face = pin.face();
            Vec3 wallPoint = pin.position().add(new Vec3(face.getModX() * 0.035,
                    face.getModY() * 0.035, face.getModZ() * 0.035));
            double heightOffset = box.getHeight() * 0.15;
            emitted += line(world, center.add(new Vec3(0, heightOffset, 0)), wallPoint, 0, 7);
            emitted += line(world, center.add(new Vec3(0, -heightOffset, 0)), wallPoint, 0, 7);
        }
        return emitted;
    }

    public int release(LivingEntity target) {
        return remaining == 0 ? 0 : puff(target.getWorld(), atHeight(target.getBoundingBox(), 0.52), 7, 0.26, FADE);
    }

    private int wrap(World world, BoundingBox box, double height, int tilt) {
        if (remaining == 0) return 0;
        Vec3 center = atHeight(box, height);
        if (!center.isFinite()) {
            return 0;
        }
        double radiusX = box.getWidthX() * 0.5 + 0.07;
        double radiusZ = box.getWidthZ() * 0.5 + 0.07;
        int count = Math.min(WRAP_POINTS, remaining);
        for (int i = 0; i < count; i++) {
            double angle = (2 * Math.PI * i) / count;
            double sine = Math.sin(angle);
            point(world, center.x() + Math.cos(angle) * radiusX,
                    center.y() + tilt * 0.12 * box.getHeight() * sine,
                    center.z() + sine * radiusZ);
        }
        return count;
    }

    private int line(World world, Vec3 start, Vec3 end, double skipNearWrist, int cap) {
        Vec3 delta = end.subtract(start);
        double distance = delta.length();
        if (!Double.isFinite(distance) || distance <= 0) {
            return 0;
        }
        double first = Math.min(skipNearWrist, distance);
        int count = Math.min(remaining, Math.min(cap, Math.max(1, (int) Math.ceil((distance - first) / 0.43))));
        for (int i = 1; i <= count; i++) {
            double fraction = (first + (distance - first) * (i / (double) count)) / distance;
            point(world, Math.fma(delta.x(), fraction, start.x()), Math.fma(delta.y(), fraction, start.y()),
                    Math.fma(delta.z(), fraction, start.z()));
        }
        return count;
    }

    private void point(World world, double x, double y, double z) {
        // Debit before the call because Paper can fail after part of an emission.
        remaining--;
        world.spawnParticle(Particle.DUST, x, y, z, 1, STRAND);
    }

    private int puff(World world, Vec3 at, int requested, double spread, Particle.DustOptions dust) {
        if (!at.isFinite()) {
            return 0;
        }
        int count = Math.min(requested, remaining);
        if (count > 0) {
            remaining -= count;
            world.spawnParticle(Particle.DUST, at.x(), at.y(), at.z(), count, spread, spread, spread, 0, dust, false);
        }
        return count;
    }

    private static Vec3 atHeight(BoundingBox box, double relativeHeight) {
        return new Vec3(box.getCenterX(), box.getMinY() + box.getHeight() * relativeHeight, box.getCenterZ());
    }
}
