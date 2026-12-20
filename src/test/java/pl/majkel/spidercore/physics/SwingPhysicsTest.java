package pl.majkel.spidercore.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SwingPhysicsTest {
    private static final double EPSILON = 1.0e-9;
    private static final PhysicsConfig CONFIG = new PhysicsConfig(4.0, 32.0, 1.65, 0.05);
    private static final SwingPhysics PHYSICS = new SwingPhysics();

    @Test
    void preservesTangentAndRemovesOutwardVelocityInSeveralDirections() {
        Vec3 anchor = new Vec3(41, 90, -23);
        for (Vec3 offset : List.of(
                new Vec3(10.01, 0, 0),
                new Vec3(0, -10.02, 0),
                new Vec3(0, 0, -10.01),
                new Vec3(6.006, 8.008, 0),
                new Vec3(-6.006, 0, 8.008))) {
            Vec3 normal = offset.multiply(1 / offset.length());
            Vec3 arbitrary = new Vec3(0.2, 0.3, -0.4);
            Vec3 tangent = arbitrary.subtract(normal.multiply(arbitrary.dot(normal)));
            Vec3 velocity = tangent.add(normal.multiply(0.75));
            SwingPhysicsResult result = solve(anchor, anchor.add(offset), velocity, 10.0);

            assertTrue(result.valid());
            assertTrue(result.changed());
            assertVector(tangent, result.velocity());
            assertEquals(0.0, result.velocity().dot(normal), EPSILON);
        }
    }

    @Test
    void leavesInwardMotionUntouchedEvenWhenRopeIsOverstretched() {
        Vec3 inward = new Vec3(-1, 0.3, -0.1);
        assertUnchanged(inward, solve(Vec3.ZERO, new Vec3(4.6, 0, 0), inward, 4));
    }

    @Test
    void leavesSlackRopeUntouchedWhenTheNextStepFits() {
        Vec3 velocity = new Vec3(0.7, 0.5, 0.25);
        assertUnchanged(velocity, solve(Vec3.ZERO, new Vec3(5, 0, 0), velocity, 12));
    }

    @Test
    void aSlackRopeStartsToConstrainAtItsPredictedLimit() {
        Vec3 position = new Vec3(9.9, 0, 0);
        var result = solve(Vec3.ZERO, position, new Vec3(0.8, 0.5, 0), 10);

        assertTrue(result.valid());
        assertTrue(result.changed());
        assertEquals(0.50, result.velocity().y(), EPSILON);
        assertTrue(result.velocity().x() >= 0);
        assertTrue(position.add(result.velocity()).length() <= 10.05 + EPSILON);
    }

    @Test
    void addsOnlyEnoughInwardTravelForFastTangentialMotionAtTheLimit() {
        Vec3 position = new Vec3(4.0, 0, 0);
        var result = solve(Vec3.ZERO, position, new Vec3(0, 1.4, 0), 4);

        assertTrue(result.valid());
        assertEquals(1.4, result.velocity().y(), EPSILON);
        assertTrue(result.velocity().x() < 0);
        assertEquals(4.05, position.add(result.velocity()).length(), EPSILON);
    }

    @Test
    void clampsConfiguredMinimumAndMaximumRopeLengths() {
        assertEquals(4.0, CONFIG.clampRopeLength(0.5));
        assertEquals(4.0, CONFIG.clampRopeLength(4.0));
        assertEquals(9.5, CONFIG.clampRopeLength(9.5));
        assertEquals(32.0, CONFIG.clampRopeLength(32.0));
        assertEquals(32.0, CONFIG.clampRopeLength(40.0));
        assertThrows(IllegalArgumentException.class, () -> CONFIG.clampRopeLength(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> CONFIG.clampRopeLength(-1.0));
    }

    @Test
    void handlesZeroVelocityAndCoincidentOrVeryClosePositions() {
        Vec3 velocity = new Vec3(0.2, -0.3, 0.4);
        assertUnchanged(velocity, solve(Vec3.ZERO, Vec3.ZERO, velocity, 4));
        assertUnchanged(velocity, solve(Vec3.ZERO, new Vec3(1e-300, -1e-300, 0), velocity, 4));
        assertUnchanged(Vec3.ZERO, solve(Vec3.ZERO, new Vec3(4, 0, 0), Vec3.ZERO, 4));
    }

    @Test
    void capsVectorMagnitudeWithoutChangingDirection() {
        Vec3 velocity = new Vec3(2.4, -1.6, 3.2);
        var result = solve(Vec3.ZERO, Vec3.ZERO, velocity, 4);

        assertTrue(result.valid());
        assertEquals(CONFIG.maxSpeed(), result.velocity().length(), EPSILON);
        assertVector(velocity.multiply(CONFIG.maxSpeed() / velocity.length()), result.velocity());
        Vec3 exactLimit = new Vec3(1.65, 0, 0);
        assertUnchanged(exactLimit, solve(Vec3.ZERO, Vec3.ZERO, exactLimit, 4));
    }

    @Test
    void appliesTheSpeedLimitAfterRemovingRadialMotion() {
        Vec3 velocity = new Vec3(2.5, 0.4, -0.3);
        var result = solve(Vec3.ZERO, new Vec3(10, 0, 0), velocity, 10);

        assertTrue(result.valid());
        assertVector(new Vec3(0, 0.4, -0.3), result.velocity());
    }

    @Test
    void invalidInputNeverProducesNanOrInfiniteVelocity() {
        for (var input : List.of(
                new SwingPhysicsInput(null, Vec3.ZERO, Vec3.ZERO, 4, CONFIG),
                new SwingPhysicsInput(Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, 4, null),
                new SwingPhysicsInput(Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, 3, CONFIG),
                new SwingPhysicsInput(Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, 33, CONFIG),
                new SwingPhysicsInput(Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, Double.NaN, CONFIG),
                new SwingPhysicsInput(Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, Double.POSITIVE_INFINITY, CONFIG),
                new SwingPhysicsInput(new Vec3(Double.NaN, 0, 0), Vec3.ZERO, Vec3.ZERO, 4, CONFIG),
                new SwingPhysicsInput(Vec3.ZERO, Vec3.ZERO, new Vec3(0, Double.NEGATIVE_INFINITY, 0), 4, CONFIG),
                new SwingPhysicsInput(new Vec3(-Double.MAX_VALUE, 0, 0),
                        new Vec3(Double.MAX_VALUE, 0, 0), Vec3.ZERO, 4, CONFIG))) {
            assertInvalid(PHYSICS.solve(input));
        }
        assertInvalid(PHYSICS.solve(null));
        assertThrows(IllegalArgumentException.class, () -> new PhysicsConfig(4, 32, Double.NaN, 0.05));
        assertThrows(IllegalArgumentException.class, () -> new PhysicsConfig(4, 3, 1.65, 0.05));
        assertThrows(IllegalArgumentException.class, () -> new PhysicsConfig(4, 32, 1.65, 4));
    }

    @Test
    void handlesExtremeFiniteSpeedAndDistanceWithoutNonfiniteResults() {
        Vec3 veryFast = new Vec3(Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE);
        var near = solve(Vec3.ZERO, new Vec3(1, 0, 0), veryFast, 4);
        assertTrue(near.valid());
        assertTrue(near.velocity().isFinite());
        assertEquals(CONFIG.maxSpeed(), near.velocity().length(), EPSILON);

        var far = solve(Vec3.ZERO, new Vec3(1e155, -1e155, 1e155), Vec3.ZERO, 32);
        assertTrue(far.valid());
        assertTrue(far.velocity().isFinite());
        assertTrue(far.velocity().length() < 0.42);
    }

    @Test
    void overstretchRecoveryIsBoundedAndDoesNotAlternateDirection() {
        Vec3 position = new Vec3(5.2, 0, 0);
        Vec3 velocity = Vec3.ZERO;
        double previousStretch = position.length() - 4.05;
        for (int tick = 0; tick < 6; tick++) {
            var result = solve(Vec3.ZERO, position, velocity, 4);
            assertTrue(result.valid());
            velocity = result.velocity();
            position = position.add(velocity);
            assertTrue(velocity.x() >= -0.413);
            assertTrue(velocity.x() <= 0);
            double stretch = Math.max(0, position.length() - 4.05);
            assertTrue(stretch <= previousStretch + EPSILON);
            previousStretch = stretch;
        }
        assertEquals(0.0, previousStretch, EPSILON);
    }

    @Test
    void forceFreeOrbitMaintainsBoundedEnergyAndRopeLength() {
        Vec3 position = new Vec3(4, 0, 0);
        Vec3 velocity = new Vec3(0, 1.4, 0);
        double initialEnergy = velocity.lengthSquared() / 2;
        for (int tick = 0; tick < 1_000; tick++) {
            var result = solve(Vec3.ZERO, position, velocity, 4);
            assertTrue(result.valid());
            velocity = result.velocity();
            position = position.add(velocity);
            assertTrue(position.length() <= 4.05 + EPSILON);
            assertTrue(position.length() >= 4 - EPSILON);
            double energy = velocity.lengthSquared() / 2;
            assertTrue(energy <= initialEnergy * 1.03, "Rope inflated energy at tick " + tick);
            assertTrue(energy >= initialEnergy * 0.95, "Rope lost tangent energy at tick " + tick);
        }
    }

    private static SwingPhysicsResult solve(Vec3 anchor, Vec3 position, Vec3 velocity, double length) {
        return PHYSICS.solve(new SwingPhysicsInput(anchor, position, velocity, length, CONFIG));
    }

    @Test
    void capsTravelAtTheOppositeRopeBoundaryWhenAOneTickStepCrossesTheAnchor() {
        var limits = new PhysicsConfig(1, 1, 3.9, 0.05);
        var solver = new SwingPhysics();
        Vec3 fast = new Vec3(-3.9, 0, 0);
        var coincident = solver.solve(new SwingPhysicsInput(Vec3.ZERO, Vec3.ZERO, fast, 1, limits));
        assertEquals(1.05, coincident.velocity().length(), 1.0e-9);
        Vec3 position = new Vec3(0.2, 0, 0);
        var crossing = solver.solve(new SwingPhysicsInput(Vec3.ZERO, position, fast, 1, limits));
        assertEquals(1.05, position.add(crossing.velocity()).length(), 1.0e-9);
    }

    private static void assertInvalid(SwingPhysicsResult result) {
        assertFalse(result.valid());
        assertFalse(result.changed());
        assertTrue(result.velocity().isFinite());
    }

    private static void assertUnchanged(Vec3 velocity, SwingPhysicsResult result) {
        assertTrue(result.valid());
        assertFalse(result.changed());
        assertSame(velocity, result.velocity());
    }

    private static void assertVector(Vec3 expected, Vec3 actual) {
        assertEquals(expected.x(), actual.x(), EPSILON);
        assertEquals(expected.y(), actual.y(), EPSILON);
        assertEquals(expected.z(), actual.z(), EPSILON);
    }
}
