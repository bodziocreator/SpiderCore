package pl.majkel.spidercore.physics;

/** Immutable vector in the units chosen by the caller. */
public record Vec3(double x, double y, double z) {
    public static final Vec3 ZERO = new Vec3(0, 0, 0);

    public static boolean finite(Vec3 vector) {
        return vector != null && vector.isFinite();
    }

    public Vec3 add(Vec3 other) {
        return new Vec3(x + other.x, y + other.y, z + other.z);
    }

    public Vec3 subtract(Vec3 other) {
        return new Vec3(x - other.x, y - other.y, z - other.z);
    }

    public Vec3 multiply(double factor) {
        return new Vec3(x * factor, y * factor, z * factor);
    }

    public double dot(Vec3 other) {
        return x * other.x + y * other.y + z * other.z;
    }

    public double lengthSquared() {
        return dot(this);
    }

    public double length() {
        double squared = lengthSquared();
        if (squared >= Double.MIN_NORMAL && Double.isFinite(squared)) {
            return Math.sqrt(squared);
        }
        return Math.hypot(Math.hypot(x, y), z);
    }

    public boolean isFinite() {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
    }

    Vec3 limitLength(double maxLength) {
        double length = length();
        if (length <= maxLength) {
            return this;
        }
        // Scale first so an overflowing norm still has a finite direction.
        double scale = Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z)));
        Vec3 scaled = new Vec3(x / scale, y / scale, z / scale);
        return scaled.multiply(maxLength / scaled.length());
    }
}
