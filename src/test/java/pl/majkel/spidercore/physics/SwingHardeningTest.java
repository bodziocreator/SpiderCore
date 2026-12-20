package pl.majkel.spidercore.physics;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SwingHardeningTest {
    private static final PhysicsConfig CONFIG = new PhysicsConfig(4, 32, 1.65, 0.05);
    private static final SwingPhysics PHYSICS = new SwingPhysics();
    private static final double STEP = 2;
    private static final double DOWNWARD_TRAVEL = 0.05;

    @Test
    void comparesPredictionAndObservedExtensionAcrossAWorstPhaseChange() {
        double[] predictedBefore = new double[360];
        double[] actualBefore = new double[360];
        double[] predictedAfter = new double[360];
        double[] actualAfter = new double[360];
        for (int tick = 0; tick < actualBefore.length; tick++) {
            double angle = tick * Math.PI / 180;
            Vec3 radial = new Vec3(Math.sin(angle), -Math.cos(angle), 0);
            Vec3 tangent = new Vec3(Math.cos(angle), Math.sin(angle), 0);
            double rope = 12;
            Vec3 position = radial.multiply(rope - 0.21);
            Vec3 velocity = radial.multiply(0.24).add(tangent.multiply(tick % 2 == 0 ? 0.33 : -0.33));
            var input = new SwingPhysicsInput(Vec3.ZERO, position, velocity, rope, CONFIG);
            Vec3 before = PHYSICS.solve(input).velocity();
            Vec3 after = PHYSICS.solvePredictive(input, STEP, DOWNWARD_TRAVEL).velocity();

            predictedBefore[tick] = extension(position.add(before), rope);
            predictedAfter[tick] = extension(advance(position, after, STEP, DOWNWARD_TRAVEL), rope);
            actualBefore[tick] = extension(advance(position, before, STEP, 0.065), rope);
            actualAfter[tick] = extension(advance(position, after, STEP, 0.065), rope);
            assertEquals(velocity.dot(tangent), after.dot(tangent), 1.0e-9);
        }

        assertTrue(summary(predictedBefore).max() <= 0.050001);
        assertTrue(summary(predictedAfter).max() <= 0.050001);
        Stretch before = summary(actualBefore);
        Stretch after = summary(actualAfter);
        System.out.printf("Phase-change fixture, predicted before=%s after=%s, observed before=%s after=%s%n",
                summary(predictedBefore), summary(predictedAfter), before, after);
        assertTrue(after.max() < before.max());
        assertTrue(after.mean() < before.mean());
        assertTrue(after.p95() < before.p95());
        assertTrue(after.max() < 0.15);
    }

    @Test
    void fiveMinuteSwingMaintainsFiniteBoundedMotionAtBothRopeLimits() {
        for (double rope : new double[]{CONFIG.minRopeLength(), CONFIG.maxRopeLength()}) {
            Vec3 position = new Vec3(rope * 0.7, -rope * Math.sqrt(0.51), 0);
            Vec3 velocity = new Vec3(0, 0, 0.35);
            double maxExtension = 0;
            for (int tick = 0; tick < 6_000; tick++) {
                var input = new SwingPhysicsInput(Vec3.ZERO, position, velocity, rope, CONFIG);
                var result = PHYSICS.solvePredictive(input, STEP, velocity.y() < -0.025 ? DOWNWARD_TRAVEL : 0);
                assertTrue(result.valid());
                assertTrue(result.velocity().isFinite());
                assertTrue(result.velocity().length() <= CONFIG.maxSpeed() + 1.0e-9);
                position = position.add(result.velocity());
                maxExtension = Math.max(maxExtension, extension(position, rope));
                velocity = result.velocity().add(new Vec3(0.015 * Math.sin(tick * 0.11), -0.0784, 0)).multiply(0.98);
            }
            assertTrue(maxExtension <= 0.15, "long-run extension on rope length " + rope + ": " + maxExtension);
        }
    }

    @Test
    void speedCapRemainsDirectionalAfterPrediction() {
        var velocity = new Vec3(3, 0, 4);
        var input = new SwingPhysicsInput(Vec3.ZERO, new Vec3(0, -4, 0), velocity, 32, CONFIG);
        var result = PHYSICS.solvePredictive(input, STEP, DOWNWARD_TRAVEL);
        assertEquals(1.65, result.velocity().length(), 1.0e-9);
        assertEquals(0.75, result.velocity().x() / result.velocity().z(), 1.0e-9);
    }

    @Test
    void coincidentAnchorCannotReverseVelocityEvenIfDropExceedsRopeLength() {
        var config = new PhysicsConfig(0.01, 1, 1.65, 0);
        var input = new SwingPhysicsInput(Vec3.ZERO, Vec3.ZERO, new Vec3(0.2, 0, 0), 0.01, config);
        var result = PHYSICS.solvePredictive(input, STEP, DOWNWARD_TRAVEL);
        assertTrue(result.valid());
        assertEquals(0, result.velocity().length());
    }

    private static Vec3 advance(Vec3 position, Vec3 velocity, double ticks, double drop) {
        return position.add(velocity.multiply(ticks)).add(new Vec3(0, -drop, 0));
    }

    private static double extension(Vec3 position, double rope) {
        return Math.max(0, position.length() - rope);
    }

    private static Stretch summary(double[] samples) {
        double[] sorted = samples.clone();
        Arrays.sort(sorted);
        return new Stretch(sorted[sorted.length - 1], Arrays.stream(samples).average().orElseThrow(),
                sorted[(int) Math.ceil(samples.length * 0.95) - 1]);
    }

    private record Stretch(double max, double mean, double p95) {}
}
