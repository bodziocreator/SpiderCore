package pl.majkel.spidercore.movement.crawl;

import pl.majkel.spidercore.physics.Vec3;

/** Orthonormal control axes and the rotation used to reach this surface. */
public final class SurfaceFrame {
    private static final double EPSILON = 1.0e-12;
    private static final Vec3 WORLD_UP = new Vec3(0, 1, 0);
    private static final Vec3 WORLD_FORWARD = new Vec3(0, 0, 1);
    private static final Vec3 WORLD_RIGHT = new Vec3(1, 0, 0);

    private final Vec3 normal;
    private final Vec3 tangentUp;
    private final Vec3 tangentRight;
    private final Vec3 previousNormal;
    private final Rotation transition;

    private SurfaceFrame(Vec3 normal, Vec3 up, Vec3 previousNormal, Rotation transition) {
        this.normal = normal;
        this.tangentRight = unit(cross(up, normal));
        this.tangentUp = unit(cross(normal, tangentRight));
        this.previousNormal = previousNormal;
        this.transition = transition;
    }

    public static SurfaceFrame create(Vec3 normal, Vec3 preferredUp) {
        Vec3 outward = unit(normal);
        Vec3 desired = unit(preferredUp);
        Vec3 projected = tangent(desired, outward);
        if (projected.length() < EPSILON) {
            Vec3 fallback = Math.abs(outward.z()) < .9 ? WORLD_FORWARD : WORLD_RIGHT;
            projected = tangent(fallback, outward);
        }
        return new SurfaceFrame(outward, unit(projected), outward, Rotation.IDENTITY);
    }

    public static SurfaceFrame wall(Vec3 normal) {
        return create(normal, WORLD_UP);
    }

    public Vec3 normal() {
        return normal;
    }

    public Vec3 tangentUp() {
        return tangentUp;
    }

    /** The chosen handedness is up × outward normal, including on ceilings. */
    public Vec3 tangentRight() {
        return tangentRight;
    }

    public Vec3 previousNormal() {
        return previousNormal;
    }

    public double transitionAngleRadians() {
        return transition.angle();
    }

    public Vec3 normalAt(double progress) {
        if (!Double.isFinite(progress) || progress < 0 || progress > 1) {
            throw new IllegalArgumentException("Invalid surface transition progress");
        }
        if (progress == 1) {
            return normal;
        }
        return transition.rotate(previousNormal, progress);
    }

    public SurfaceFrame transportTo(Vec3 newNormal) {
        Vec3 target = unit(newNormal);
        Vec3 axis = cross(normal, target);
        double sine = axis.length();
        double cosine = Math.max(-1, Math.min(1, normal.dot(target)));
        Rotation rotation;
        if (sine >= EPSILON) {
            rotation = new Rotation(unit(axis), Math.atan2(sine, cosine));
        } else if (cosine < 0) {
            // A half turn has no unique axis. Retain the old forward direction.
            rotation = new Rotation(tangentUp, Math.PI);
        } else {
            rotation = Rotation.IDENTITY;
        }
        return new SurfaceFrame(target, rotation.rotate(tangentUp, 1), normal, rotation);
    }

    /** Rotates only inherited tangential movement. Adhesion belongs to the new plane. */
    public Vec3 transportVelocity(Vec3 previousVelocity) {
        if (previousVelocity == null || !previousVelocity.isFinite() || !Double.isFinite(previousVelocity.length())) {
            return Vec3.ZERO;
        }
        Vec3 rotated = transition.rotate(tangent(previousVelocity, previousNormal), 1);
        Vec3 result = tangent(rotated, normal);
        return result.isFinite() ? result : Vec3.ZERO;
    }

    private static Vec3 tangent(Vec3 vector, Vec3 normal) {
        return vector.subtract(normal.multiply(vector.dot(normal)));
    }

    private static Vec3 unit(Vec3 vector) {
        if (vector == null || !vector.isFinite()) {
            throw new IllegalArgumentException("Expected a finite surface direction");
        }
        double scale = Math.max(Math.abs(vector.x()), Math.max(Math.abs(vector.y()), Math.abs(vector.z())));
        if (scale == 0) {
            throw new IllegalArgumentException("Surface direction cannot be zero");
        }
        Vec3 scaled = new Vec3(vector.x() / scale, vector.y() / scale, vector.z() / scale);
        return scaled.multiply(1 / scaled.length());
    }

    private static Vec3 cross(Vec3 left, Vec3 right) {
        return new Vec3(
                left.y() * right.z() - left.z() * right.y(),
                left.z() * right.x() - left.x() * right.z(),
                left.x() * right.y() - left.y() * right.x());
    }

    private record Rotation(Vec3 axis, double angle) {
        private static final Rotation IDENTITY = new Rotation(Vec3.ZERO, 0);

        Vec3 rotate(Vec3 vector, double fraction) {
            double radians = angle * fraction;
            if (radians == 0) {
                return vector;
            }
            double sine = Math.sin(radians);
            double cosine = Math.cos(radians);
            return vector.multiply(cosine).add(cross(axis, vector).multiply(sine))
                    .add(axis.multiply(axis.dot(vector) * (1 - cosine)));
        }
    }
}
