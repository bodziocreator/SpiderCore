package pl.majkel.spidercore.movement.crawl;

/** Validated snapshot of Wall Crawl settings. Distances are in blocks and time in ticks. */
public record WallCrawlConfig(
        boolean enabled,
        double attachRange,
        double surfaceDistance,
        double normalSpeed,
        double sprintSpeed,
        double sneakSpeed,
        double acceleration,
        double deceleration,
        double maxAdhesionSpeed,
        int surfaceCheckInterval,
        int detachGraceTicks,
        int maxParticlesPerPlayer,
        Surfaces surfaces,
        Traversal traversal,
        WallJump wallJump,
        Reattach reattach
) {
    public WallCrawlConfig {
        if (!positive(attachRange) || !Double.isFinite(surfaceDistance)
                || surfaceDistance < 0 || surfaceDistance >= attachRange
                || !positive(sneakSpeed) || !positive(normalSpeed) || !positive(sprintSpeed)
                || sneakSpeed > normalSpeed || normalSpeed > sprintSpeed
                || !positive(acceleration) || !positive(deceleration) || !positive(maxAdhesionSpeed)
                || surfaceCheckInterval < 1 || detachGraceTicks < 0 || maxParticlesPerPlayer < 0
                || surfaces == null || traversal == null || wallJump == null || reattach == null) {
            throw new IllegalArgumentException("Invalid Wall Crawl configuration");
        }
    }

    public WallCrawlConfig(boolean enabled, double attachRange, double surfaceDistance, double normalSpeed,
                         double sprintSpeed, double sneakSpeed, double acceleration, double deceleration,
                         double maxAdhesionSpeed, int surfaceCheckInterval, int detachGraceTicks, int maxParticlesPerPlayer) {
        this(enabled, attachRange, surfaceDistance, normalSpeed, sprintSpeed, sneakSpeed, acceleration, deceleration,
                maxAdhesionSpeed, surfaceCheckInterval, detachGraceTicks, maxParticlesPerPlayer,
                new Surfaces(true, true), new Traversal(true, true, true, 100, .20),
                new WallJump(true, .45, .42, 12, 1.35), new Reattach(8, true));
    }

    public record Surfaces(boolean walls, boolean ceilings) {}

    public record Traversal(boolean cornerTransitions, boolean wallToCeiling, boolean ceilingToWall,
                            double maxTransitionAngle, double transitionSpeed) {
        public Traversal {
            if (!positive(maxTransitionAngle) || maxTransitionAngle > 180 || !positive(transitionSpeed)) {
                throw new IllegalArgumentException("Invalid surface transition limits");
            }
        }
    }

    public record WallJump(boolean enabled, double horizontalImpulse, double verticalImpulse, int cooldownTicks,
                           double maxSpeed) {
        public WallJump {
            if (!positive(horizontalImpulse) || !positive(verticalImpulse) || cooldownTicks < 0 || !positive(maxSpeed)) {
                throw new IllegalArgumentException("Invalid wall jump limits");
            }
        }
    }

    public record Reattach(int cooldownTicks, boolean requireSurfaceChangeOrDistance) {
        public Reattach {
            if (cooldownTicks < 0) {
                throw new IllegalArgumentException("Invalid Wall Crawl reattach delay");
            }
        }
    }

    public static WallCrawlConfig defaults() {
        return new WallCrawlConfig(true, 1.5, 0.05, 0.22, 0.40, 0.10, 0.06, 0.08, 0.12, 1, 3, 8);
    }

    private static boolean positive(double value) {
        return Double.isFinite(value) && value > 0;
    }
}
