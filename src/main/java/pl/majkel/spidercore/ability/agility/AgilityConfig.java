package pl.majkel.spidercore.ability.agility;

/** Immutable settings. Speeds are expressed in blocks and ticks. */
public record AgilityConfig(boolean enabled, double movementSpeedMultiplier, double jumpVelocityMultiplier,
                            double fallDamageReduction, boolean airControlEnabled, double airControlStrength,
                            double turnDegrees, double diveAcceleration, double diveMaxFallSpeed) {
    public AgilityConfig(boolean enabled, double movement, double jump, double fall, boolean air, double strength) {
        this(enabled, movement, jump, fall, air, strength, 2, .07, 2.2);
    }

    public AgilityConfig {
        if (!within(movementSpeedMultiplier, 1, 1.5) || !within(jumpVelocityMultiplier, 1, 1.75)
                || !within(fallDamageReduction, 0, .95) || !within(airControlStrength, 0, .08)
                || !within(turnDegrees, 0, 15) || !within(diveAcceleration, 0, .3)
                || !within(diveMaxFallSpeed, .1, 3.9)) {
            throw new IllegalArgumentException("Invalid enhanced agility settings");
        }
    }

    private static boolean within(double value, double minimum, double maximum) {
        return Double.isFinite(value) && value >= minimum && value <= maximum;
    }
}
