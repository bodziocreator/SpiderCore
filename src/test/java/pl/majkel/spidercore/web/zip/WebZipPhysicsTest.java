package pl.majkel.spidercore.web.zip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import org.junit.jupiter.api.Test;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.zip.WebZipPhysics.Phase;

final class WebZipPhysicsTest {
    private static final double EPSILON = 1.0e-9;
    private static final WebZipConfig CONFIG = WebZipConfig.defaults();
    private static final Vec3 FAR = new Vec3(32, 0, 0);

    private final WebZipPhysics physics = new WebZipPhysics();

    @Test
    void acceleratesFromRestAlongTheFullDirection() {
        Vec3 diagonal = new Vec3(8, 8, 0);
        var result = physics.step(Vec3.ZERO, Vec3.ZERO, diagonal, CONFIG, 1);
        assertEquals(Phase.ACCELERATING, result.phase());
        assertEquals(CONFIG.maxAcceleration(), result.velocity().length(), EPSILON);
        assertEquals(result.velocity().x(), result.velocity().y(), EPSILON);
        assertEquals(0, result.velocity().z(), EPSILON);
    }

    @Test
    void acceleratesWithExistingVelocityAndHonorsFractionalTicks() {
        Vec3 input = new Vec3(0.35, 0, 0);
        var result = physics.step(Vec3.ZERO, input, FAR, CONFIG, 0.5);
        assertEquals(0.35 + 0.5 * CONFIG.maxAcceleration(), result.velocity().x(), EPSILON);
    }

    @Test
    void tangentChangesGradually() {
        Vec3 input = new Vec3(0.1, 0, 0.9);
        var result = physics.step(Vec3.ZERO, input, FAR, CONFIG, 1);
        assertTrue(result.velocity().x() > input.x());
        assertTrue(result.velocity().z() >= input.z() - CONFIG.maxDeceleration());
        assertTrue(result.velocity().z() < input.z());
        assertTrue(result.velocity().subtract(input).length() <= CONFIG.maxDeceleration() + EPSILON);
    }

    @Test
    void steeringThatIncreasesSpeedUsesTheAccelerationLimit() {
        Vec3 input = new Vec3(0.10, 0, 0.354);
        var result = physics.step(Vec3.ZERO, input, FAR, CONFIG, 1);
        assertTrue(result.velocity().length() > input.length());
        assertEquals(CONFIG.maxAcceleration(), result.velocity().subtract(input).length(), EPSILON);
    }

    @Test
    void capsTheWholeVector() {
        Vec3 diagonal = new Vec3(16, 16, 16);
        Vec3 input = new Vec3(0.72, 0.72, 0.72);
        var result = physics.step(Vec3.ZERO, input, diagonal, CONFIG, 1);
        assertEquals(Phase.CRUISING, result.phase());
        assertEquals(CONFIG.maxSpeed(), result.velocity().length(), EPSILON);
        assertEquals(result.velocity().x(), result.velocity().y(), EPSILON);
        assertEquals(result.velocity().x(), result.velocity().z(), EPSILON);
    }

    @Test
    void inheritedOverCapVelocityIsReducedWithinTheDecelerationLimit() {
        Vec3 input = new Vec3(1.65, 0, 0);
        var first = physics.step(Vec3.ZERO, input, FAR, CONFIG, 1);
        assertEquals(Phase.BRAKING, first.phase());
        assertEquals(1.65 - CONFIG.maxDeceleration(), first.velocity().x(), EPSILON);
        var second = physics.step(first.velocity(), first.velocity(), FAR, CONFIG, 1);
        assertEquals(CONFIG.maxSpeed(), second.velocity().x(), EPSILON);
    }

    @Test
    void brakesProgressivelyNearTheTarget() {
        Vec3 input = new Vec3(1, 0, 0);
        var result = physics.step(Vec3.ZERO, input, new Vec3(1.4, 0, 0), CONFIG, 1);
        assertEquals(Phase.BRAKING, result.phase());
        assertEquals(1 - CONFIG.maxDeceleration(), result.velocity().x(), EPSILON);
    }

    @Test
    void stoppingSpeedIncludesReserveForDiscreteTravel() {
        double deceleration = CONFIG.maxDeceleration();
        double distance = 4;
        double velocity = WebZipPhysics.stoppingSpeed(distance, deceleration, 1);
        assertTrue(velocity < Math.sqrt(2 * deceleration * distance));
        assertEquals(distance, velocity * velocity / (2 * deceleration) + 0.5 * velocity, EPSILON);
        assertEquals(0.001, WebZipPhysics.stoppingSpeed(0.001, deceleration, 1), EPSILON);
    }

    @Test
    void completesShortAndLongTraversalsWithoutOvershooting() {
        verifyTraversal(new Vec3(4, 0, 0), Vec3.ZERO);
        var phases = verifyTraversal(FAR, Vec3.ZERO);
        assertTrue(phases.contains(Phase.CRUISING));
        assertTrue(phases.contains(Phase.BRAKING));
    }

    @Test
    void completesObliqueTravelWithTangentialStartingMomentum() {
        verifyTraversal(new Vec3(14, 11, -9), new Vec3(0, 0, 0.5));
        verifyTraversal(new Vec3(-18, -8, 12), new Vec3(0, -0.5, 0));
    }

    @Test
    void risesAndDescendsWithExternalGravityAndDrag() {
        verifyVerticalTraversal(32);
        verifyVerticalTraversal(-32);
    }

    @Test
    void arrivalDoesNotWriteAZeroOrBoostOverAnExistingVelocity() {
        Vec3 input = new Vec3(0.11, 0, 0.07);
        var result = physics.step(FAR, input, FAR, CONFIG, 1);
        assertEquals(Phase.ARRIVED, result.phase());
        assertEquals(input, result.velocity());
        assertEquals(Phase.ARRIVED, physics.step(FAR, Vec3.ZERO, FAR, CONFIG, 1).phase());
    }

    @Test
    void invalidAndOverflowingInputsReturnAFiniteInvalidResult() {
        assertInvalid(physics.step(null, Vec3.ZERO, FAR, CONFIG, 1));
        assertInvalid(physics.step(Vec3.ZERO, Vec3.ZERO, FAR, null, 1));
        assertInvalid(physics.step(Vec3.ZERO, new Vec3(Double.NaN, 0, 0), FAR, CONFIG, 1));
        assertInvalid(physics.step(Vec3.ZERO, Vec3.ZERO, new Vec3(Double.POSITIVE_INFINITY, 0, 0), CONFIG, 1));
        assertInvalid(physics.step(new Vec3(Double.MAX_VALUE, 0, 0), Vec3.ZERO,
                new Vec3(-Double.MAX_VALUE, 0, 0), CONFIG, 1));
        assertInvalid(physics.step(Vec3.ZERO, Vec3.ZERO, FAR, CONFIG, 0));
        assertInvalid(physics.step(Vec3.ZERO, Vec3.ZERO, FAR, CONFIG, Double.POSITIVE_INFINITY));
    }

    @Test
    void rejectsConfigurationWithInvalidRangesAndValues() {
        assertThrows(IllegalArgumentException.class,
                () -> new WebZipConfig(true, 4, 32, 1.35, 0.16, 0.18, 0.65, 0.2, 80, 15, 0.25, 8));
        assertThrows(IllegalArgumentException.class,
                () -> new WebZipConfig(true, 32, 4, 1.35, Double.NaN, 0.18, 0.65, 0.2, 80, 15, 0.25, 8));
        assertThrows(IllegalArgumentException.class,
                () -> new WebZipConfig(true, 32, 4, 1.35, 0.16, 0, 0.65, 0.2, 80, 15, 0.25, 8));
        assertThrows(IllegalArgumentException.class,
                () -> new WebZipConfig(true, 32, 4, 1.35, 0.16, 0.18, 0.65, 1.5, 80, 15, 0.25, 8));
    }

    private EnumSet<Phase> verifyTraversal(Vec3 destination, Vec3 velocity) {
        Vec3 position = Vec3.ZERO;
        EnumSet<Phase> phases = EnumSet.noneOf(Phase.class);
        for (int tick = 0; tick < CONFIG.maxDurationTicks(); tick++) {
            var result = physics.step(position, velocity, destination, CONFIG, 1);
            phases.add(result.phase());
            assertFalse(phases.contains(Phase.INVALID));
            assertTrue(result.velocity().isFinite());
            assertTrue(result.velocity().length() <= CONFIG.maxSpeed() + EPSILON);
            assertTrue(result.velocity().subtract(velocity).length() <= CONFIG.maxDeceleration() + EPSILON);
            if (result.phase() == Phase.ARRIVED) {
                assertTrue(result.distance() <= CONFIG.arrivalRadius());
                assertTrue(result.velocity().length() <= CONFIG.arrivalSpeed());
                assertTrue(position.add(velocity).subtract(destination).dot(destination) <= EPSILON);
                return phases;
            }
            velocity = result.velocity();
            position = position.add(velocity);
            assertTrue(position.subtract(destination).dot(destination) <= EPSILON);
        }
        throw new AssertionError("Web Zip did not arrive within its tick limit");
    }

    private void verifyVerticalTraversal(double height) {
        Vec3 position = Vec3.ZERO;
        Vec3 velocity = Vec3.ZERO;
        Vec3 destination = new Vec3(0, height, 0);
        for (int tick = 0; tick < CONFIG.maxDurationTicks(); tick++) {
            var result = physics.step(position, velocity, destination, CONFIG, 1, 0.08);
            assertTrue(result.phase() != Phase.INVALID);
            if (result.phase() == Phase.ARRIVED) {
                assertTrue(result.distance() <= CONFIG.arrivalRadius());
                return;
            }
            position = position.add(result.velocity());
            assertTrue((position.y() - height) * Math.signum(height) <= EPSILON);
            // Approximate a native movement step with externally applied gravity.
            velocity = new Vec3(0, (result.velocity().y() - 0.08) * 0.98, 0);
        }
        throw new AssertionError("Vertical Web Zip did not arrive within its tick limit");
    }

    private static void assertInvalid(WebZipPhysics.Result result) {
        assertEquals(Phase.INVALID, result.phase());
        assertTrue(result.velocity().isFinite());
        assertTrue(Double.isFinite(result.distance()));
    }
}
