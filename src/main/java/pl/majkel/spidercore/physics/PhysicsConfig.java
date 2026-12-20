package pl.majkel.spidercore.physics;

public record PhysicsConfig(
        double minRopeLength,
        double maxRopeLength,
        double maxSpeed,
        double constraintTolerance
) {
    public PhysicsConfig {
        if (!Double.isFinite(minRopeLength) || minRopeLength <= 0
                || !Double.isFinite(maxRopeLength) || maxRopeLength < minRopeLength
                || !Double.isFinite(maxSpeed) || maxSpeed <= 0
                || !Double.isFinite(constraintTolerance) || constraintTolerance < 0
                || constraintTolerance >= minRopeLength
                || !Double.isFinite(maxRopeLength + constraintTolerance)) {
            throw new IllegalArgumentException("Invalid swing physics configuration");
        }
    }

    public double clampRopeLength(double distance) {
        if (!Double.isFinite(distance) || distance < 0) {
            throw new IllegalArgumentException("Rope distance must be finite and nonnegative");
        }
        return Math.clamp(distance, minRopeLength, maxRopeLength);
    }

    boolean acceptsRopeLength(double ropeLength) {
        return Double.isFinite(ropeLength) && ropeLength >= minRopeLength && ropeLength <= maxRopeLength;
    }
}
