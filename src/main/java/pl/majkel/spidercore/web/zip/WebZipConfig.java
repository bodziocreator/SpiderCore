package pl.majkel.spidercore.web.zip;

/** Validated snapshot of Web Zip settings. */
public record WebZipConfig(
        boolean enabled,
        double maxRange,
        double minRange,
        double maxSpeed,
        double maxAcceleration,
        double maxDeceleration,
        double arrivalRadius,
        double arrivalSpeed,
        int maxDurationTicks,
        int cooldownTicks,
        double safeClearance,
        int stuckTimeoutTicks
) {
    public WebZipConfig {
        if (!positive(maxRange) || !positive(minRange) || minRange > maxRange
                || !positive(maxSpeed) || !positive(maxAcceleration) || !positive(maxDeceleration)
                || !positive(arrivalRadius) || !positive(arrivalSpeed) || arrivalSpeed > maxSpeed
                || maxDurationTicks < 1 || cooldownTicks < 0 || !positive(safeClearance)
                || stuckTimeoutTicks < 1 || stuckTimeoutTicks > maxDurationTicks) {
            throw new IllegalArgumentException("Invalid Web Zip configuration");
        }
    }

    public static WebZipConfig defaults() {
        return new WebZipConfig(true, 32, 4, 1.35, 0.16, 0.18, 0.65, 0.20, 80, 15, 0.25, 8);
    }

    private static boolean positive(double value) {
        return Double.isFinite(value) && value > 0;
    }
}
