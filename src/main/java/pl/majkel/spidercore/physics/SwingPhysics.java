package pl.majkel.spidercore.physics;

/** Resolves the velocity constraint for one tick without integrating gravity or player position. */
public final class SwingPhysics {
    private static final double MIN_RADIAL_DISTANCE = 1.0e-12;
    private static final double RECOVERY_FRACTION = 0.45;
    private static final double MAX_INWARD_CORRECTION_FRACTION = 0.25;

    public SwingPhysicsResult solve(SwingPhysicsInput input) {
        return solve(input, 1, 0);
    }

    /**
     * Predicts a slightly longer client step while a velocity update is in flight.
     * Downward travel is used only in the constraint calculation.
     */
    public SwingPhysicsResult solvePredictive(SwingPhysicsInput input, double travelTicks, double downwardTravel) {
        if (!Double.isFinite(travelTicks) || travelTicks < 1 || travelTicks > 2
                || !Double.isFinite(downwardTravel) || downwardTravel < 0 || downwardTravel > 0.1) {
            return SwingPhysicsResult.INVALID;
        }
        return solve(input, travelTicks, downwardTravel);
    }

    private SwingPhysicsResult solve(SwingPhysicsInput input, double travelTicks, double downwardTravel) {
        if (input == null || input.config() == null || !Vec3.finite(input.anchor())
                || !Vec3.finite(input.position()) || !Vec3.finite(input.velocity())
                || !input.config().acceptsRopeLength(input.ropeLength())) {
            return SwingPhysicsResult.INVALID;
        }

        PhysicsConfig config = input.config();
        Vec3 originalVelocity = input.velocity();
        Vec3 offset = input.position().subtract(input.anchor());
        double distance = offset.length();
        if (!Double.isFinite(distance)) {
            return SwingPhysicsResult.INVALID;
        }
        if (distance <= MIN_RADIAL_DISTANCE) {
            double radius = input.ropeLength() + config.constraintTolerance();
            double limit = Math.min(config.maxSpeed(), Math.max(0, (radius - distance - downwardTravel) / travelTicks));
            return result(originalVelocity, originalVelocity.limitLength(limit));
        }

        double speed = originalVelocity.length();
        if (distance < input.ropeLength()
                && distance + Math.min(speed, config.maxSpeed()) * travelTicks + downwardTravel
                        <= input.ropeLength() + config.constraintTolerance()) {
            return result(originalVelocity, speed <= config.maxSpeed()
                    ? originalVelocity : originalVelocity.limitLength(config.maxSpeed()));
        }

        Vec3 normal = offset.multiply(1.0 / distance);
        Vec3 velocity = Double.isFinite(speed)
                ? originalVelocity : originalVelocity.limitLength(config.maxSpeed());
        double radial = velocity.dot(normal);
        Vec3 tangent = velocity.subtract(normal.multiply(radial));
        if (!Double.isFinite(radial) || !tangent.isFinite()) {
            return SwingPhysicsResult.INVALID;
        }

        // Short arcs can exceed the chord available to the two-tick prediction.
        // Spend only the bounded inward correction and reserve room for downward travel.
        double radius = input.ropeLength() + config.constraintTolerance();
        double inward = config.maxSpeed() * MAX_INWARD_CORRECTION_FRACTION;
        double nearest = Math.max(0, Math.min(distance, radius) - inward);
        double chord = Math.sqrt(Math.max(0, (radius - nearest) * (radius + nearest)));
        double tangentSpeed = tangent.length();
        if (Double.isFinite(chord) && tangentSpeed > MIN_RADIAL_DISTANCE
                && tangentSpeed * travelTicks + downwardTravel > chord && distance >= input.ropeLength() - speed * travelTicks) {
            double available = Math.max(0, chord - downwardTravel);
            travelTicks = Math.max(1, Math.min(travelTicks, available / tangentSpeed));
            if (tangentSpeed > available && distance >= input.ropeLength() - config.constraintTolerance()) {
                tangent = tangent.limitLength(available);
                velocity = tangent.add(normal.multiply(radial));
            }
        }

        double gravityRadial = -downwardTravel * normal.y();
        double predictedRadial = radial * travelTicks + gravityRadial;
        Vec3 predictedTangent = tangent.limitLength(config.maxSpeed()).multiply(travelTicks);
        if (downwardTravel > 0) {
            predictedTangent = predictedTangent.add(new Vec3(0, -downwardTravel, 0))
                    .subtract(normal.multiply(gravityRadial));
        }
        double allowedTravel = constrainedRadial(distance, input.ropeLength(), config,
                predictedRadial, predictedTangent.length());
        double allowedRadial = allowedTravel == predictedRadial ? radial : (allowedTravel - gravityRadial) / travelTicks;
        if (distance >= input.ropeLength() && radial > 0) {
            allowedRadial = Math.min(0, allowedRadial);
        }
        if (allowedRadial != radial) {
            velocity = tangent.add(normal.multiply(allowedRadial));
        }
        return velocity.isFinite()
                ? result(originalVelocity, velocity.limitLength(config.maxSpeed()))
                : SwingPhysicsResult.INVALID;
    }

    private static double constrainedRadial(double distance, double ropeLength, PhysicsConfig config,
                                            double radial, double tangentTravel) {
        double limit = distance >= ropeLength ? Math.min(radial, 0) : radial;
        double toleratedRadius = ropeLength + config.constraintTolerance();
        double stretch = Math.max(0, distance - toleratedRadius);
        double targetRadius = Math.max(toleratedRadius, distance - stretch * RECOVERY_FRACTION);
        double endRadialDistance = distance + limit;
        if (Math.hypot(endRadialDistance, tangentTravel) <= targetRadius) {
            return limit;
        }

        // Solve (distance + radial)^2 + tangentTravel^2 <= targetRadius^2 for radial.
        double ratio = Math.min(1, tangentTravel / targetRadius);
        double radialExtent = targetRadius * Math.sqrt((1 - ratio) * (1 + ratio));
        if (endRadialDistance < 0) {
            return Math.max(limit, -radialExtent - distance);
        }
        double predictedLimit = radialExtent - distance;
        double inwardCap = -config.maxSpeed() * MAX_INWARD_CORRECTION_FRACTION;
        return Math.min(limit, Math.max(inwardCap, predictedLimit));
    }

    private static SwingPhysicsResult result(Vec3 original, Vec3 corrected) {
        return corrected.isFinite()
                ? new SwingPhysicsResult(corrected, true, !corrected.equals(original))
                : SwingPhysicsResult.INVALID;
    }
}
