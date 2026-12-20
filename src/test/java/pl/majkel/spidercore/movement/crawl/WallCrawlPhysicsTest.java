package pl.majkel.spidercore.movement.crawl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import pl.majkel.spidercore.movement.crawl.WallCrawlPhysics.Input;
import pl.majkel.spidercore.physics.Vec3;

final class WallCrawlPhysicsTest {
    private static final double EPSILON = 1.0e-9;
    private static final WallCrawlConfig CONFIG = WallCrawlConfig.defaults();
    private static final Vec3 NORTH = new Vec3(0, 0, -1);
    private static final Vec3 WEST = new Vec3(-1, 0, 0);
    private static final Input UP = new Input(true, false, false, false, false, false);
    private static final Input DOWN = new Input(false, true, false, false, false, false);
    private static final Input LEFT = new Input(false, false, true, false, false, false);
    private static final Input RIGHT = new Input(false, false, false, true, false, false);

    @Test
    void forwardClimbsUp() {
        assertVector(new Vec3(0, CONFIG.acceleration(), 0), step(Vec3.ZERO, NORTH, UP));
    }

    @Test
    void backwardClimbsDown() {
        assertVector(new Vec3(0, -CONFIG.acceleration(), 0), step(Vec3.ZERO, NORTH, DOWN));
    }

    @Test
    void leftFollowsTheNegativeRightAxis() {
        assertVector(new Vec3(CONFIG.acceleration(), 0, 0), step(Vec3.ZERO, NORTH, LEFT));
    }

    @Test
    void rightFollowsThePositiveRightAxis() {
        assertVector(new Vec3(-CONFIG.acceleration(), 0, 0), step(Vec3.ZERO, NORTH, RIGHT));
    }

    @Test
    void diagonalHasTheRequestedComponentsAndNoExtraSpeed() {
        Input upAndRight = new Input(true, false, false, true, false, false);
        Vec3 diagonal = settle(NORTH, upAndRight);
        double perAxis = CONFIG.normalSpeed() / Math.sqrt(2);
        assertVector(new Vec3(-perAxis, perAxis, 0), diagonal);
        assertEquals(settle(NORTH, UP).length(), diagonal.length(), EPSILON);
        assertEquals(0, diagonal.dot(NORTH), EPSILON);
    }

    @Test
    void oppositeButtonsCancelOnBothAxes() {
        Input both = new Input(true, true, true, true, false, false);
        assertVector(Vec3.ZERO, step(Vec3.ZERO, NORTH, both));
    }

    @Test
    void sprintAndSneakUseTheirOwnCapsAndSneakTakesPriority() {
        Input sprinting = new Input(true, false, false, false, true, false);
        Input sneakingWithSprintPressed = new Input(true, false, false, false, true, true);
        assertEquals(CONFIG.sprintSpeed(), settle(NORTH, sprinting).length(), EPSILON);
        assertEquals(CONFIG.sneakSpeed(), settle(NORTH, sneakingWithSprintPressed).length(), EPSILON);
    }

    @Test
    void accelerationUsesElapsedTimeAndReachesTheConfiguredLimit() {
        var halfTick = WallCrawlPhysics.solve(Vec3.ZERO, NORTH, CONFIG.surfaceDistance(), UP, CONFIG, 0.5);
        assertTrue(halfTick.valid());
        assertEquals(CONFIG.acceleration() * 0.5, halfTick.velocity().length(), EPSILON);
        Vec3 tickOne = step(Vec3.ZERO, NORTH, UP);
        Vec3 tickTwo = step(tickOne, NORTH, UP);
        assertEquals(2 * CONFIG.acceleration(), tickTwo.y(), EPSILON);
        assertEquals(CONFIG.normalSpeed(), settle(NORTH, UP).y(), EPSILON);
    }

    @Test
    void releasingInputBrakesGraduallyThenRestsWithoutDownwardMotion() {
        Vec3 moving = settle(NORTH, UP);
        Vec3 firstBrake = step(moving, NORTH, Input.NONE);
        Vec3 secondBrake = step(firstBrake, NORTH, Input.NONE);
        assertEquals(CONFIG.normalSpeed() - CONFIG.deceleration(), firstBrake.y(), EPSILON);
        assertEquals(CONFIG.normalSpeed() - 2 * CONFIG.deceleration(), secondBrake.y(), EPSILON);
        Vec3 stopped = step(secondBrake, NORTH, Input.NONE);
        for (int tick = 0; tick < 600; tick++) {
            assertVector(Vec3.ZERO, stopped);
            stopped = step(stopped, NORTH, Input.NONE);
        }
    }

    @Test
    void switchingFromSprintToSneakDeceleratesAcrossMultipleTicks() {
        Input sprint = new Input(true, false, false, false, true, false);
        Input sneak = new Input(true, false, false, false, false, true);
        Vec3 moving = settle(NORTH, sprint);
        Vec3 first = step(moving, NORTH, sneak);
        assertEquals(CONFIG.sprintSpeed() - CONFIG.deceleration(), first.y(), EPSILON);
        assertTrue(first.y() > CONFIG.sneakSpeed());
    }

    @Test
    void adhesionConvergesOnTheGapWithoutCrossingItOrOscillating() {
        converges(1.25, true);
        converges(0.0, false);
    }

    @Test
    void adhesionVelocityIsSymmetricallyLimitedAndDamped() {
        var fromFar = WallCrawlPhysics.solve(Vec3.ZERO, NORTH, 1, Input.NONE, CONFIG, 1);
        var fromInside = WallCrawlPhysics.solve(Vec3.ZERO, NORTH, -1, Input.NONE, CONFIG, 1);
        assertTrue(fromFar.valid());
        assertTrue(fromInside.valid());
        assertEquals(-CONFIG.maxAdhesionSpeed(), fromFar.velocity().dot(NORTH), EPSILON);
        assertEquals(CONFIG.maxAdhesionSpeed(), fromInside.velocity().dot(NORTH), EPSILON);

        var atRest = WallCrawlPhysics.solve(Vec3.ZERO, NORTH, 0.12, Input.NONE, CONFIG, 1);
        var approaching = WallCrawlPhysics.solve(NORTH.multiply(-0.02), NORTH, 0.12, Input.NONE, CONFIG, 1);
        assertTrue(approaching.velocity().length() < atRest.velocity().length());
    }

    @Test
    void normalChangeReprojectsVelocityAndChangesLocalRightAxis() {
        Vec3 onNorth = settle(NORTH, RIGHT);
        Vec3 onWest = step(onNorth, WEST, RIGHT);
        assertVector(new Vec3(0, 0, CONFIG.acceleration()), onWest);
        assertEquals(0, onWest.dot(WEST), EPSILON);
    }

    @Test
    void inheritedTangentialSpeedCannotExceedSprintCap() {
        Vec3 moving = new Vec3(2.1, 0.3, 0);
        Vec3 output = step(moving, NORTH, LEFT);
        assertTrue(output.length() <= CONFIG.sprintSpeed() + EPSILON);
    }

    @Test
    void nanNeverLeaksToOutput() {
        assertInvalid(WallCrawlPhysics.solve(new Vec3(Double.NaN, 0, 0), NORTH, 0, UP, CONFIG, 1));
        assertInvalid(WallCrawlPhysics.solve(Vec3.ZERO, NORTH, Double.NaN, UP, CONFIG, 1));
        assertInvalid(WallCrawlPhysics.solve(Vec3.ZERO, NORTH, 0, UP, CONFIG, Double.NaN));
    }

    @Test
    void infinityAndOverflowNeverLeakToOutput() {
        assertInvalid(WallCrawlPhysics.solve(Vec3.ZERO, NORTH, Double.POSITIVE_INFINITY, UP, CONFIG, 1));
        assertInvalid(WallCrawlPhysics.solve(Vec3.ZERO, NORTH, 0, UP, CONFIG, Double.POSITIVE_INFINITY));
        assertInvalid(WallCrawlPhysics.solve(new Vec3(Double.MAX_VALUE, Double.MAX_VALUE, 0),
                NORTH, 0, UP, CONFIG, 1));
    }

    @Test
    void rejectsInvalidInputsAndNonVerticalPlanes() {
        assertInvalid(WallCrawlPhysics.solve(null, NORTH, 0, UP, CONFIG, 1));
        assertInvalid(WallCrawlPhysics.solve(Vec3.ZERO, Vec3.ZERO, 0, UP, CONFIG, 1));
        assertInvalid(WallCrawlPhysics.solve(Vec3.ZERO, new Vec3(0, 1, 0), 0, UP, CONFIG, 1));
        assertInvalid(WallCrawlPhysics.solve(Vec3.ZERO, NORTH, 0, null, CONFIG, 1));
        assertInvalid(WallCrawlPhysics.solve(Vec3.ZERO, NORTH, 0, UP, null, 1));
        assertInvalid(WallCrawlPhysics.solve(Vec3.ZERO, NORTH, 0, UP, CONFIG, 0));
    }

    @Test
    void configurationRejectsInvalidRangesAndNonFiniteValues() {
        assertThrows(IllegalArgumentException.class,
                () -> new WallCrawlConfig(true, 1.5, 1.5, 0.22, 0.40, 0.1, 0.06, 0.08, 0.12, 1, 3, 8));
        assertThrows(IllegalArgumentException.class,
                () -> new WallCrawlConfig(true, 1.5, 0.05, 0.22, 0.4, 0.3, 0.06, 0.08, 0.12, 1, 3, 8));
        assertThrows(IllegalArgumentException.class,
                () -> new WallCrawlConfig(true, 1.5, 0.05, 0.22, 0.4, 0.1, Double.NaN, 0.08, 0.12, 1, 3, 8));
        assertThrows(IllegalArgumentException.class,
                () -> new WallCrawlConfig(true, 1.5, 0.05, 0.22, 0.4, 0.1, 0.06, 0.08,
                        Double.POSITIVE_INFINITY, 1, 3, 8));
    }

    private static Vec3 settle(Vec3 normal, Input input) {
        Vec3 velocity = Vec3.ZERO;
        for (int tick = 0; tick < 16; tick++) {
            velocity = step(velocity, normal, input);
        }
        return velocity;
    }

    private static Vec3 step(Vec3 velocity, Vec3 normal, Input input) {
        var result = WallCrawlPhysics.solve(velocity, normal, CONFIG.surfaceDistance(), input, CONFIG, 1);
        assertTrue(result.valid());
        return result.velocity();
    }

    private static void converges(double gap, boolean aboveTarget) {
        Vec3 velocity = Vec3.ZERO;
        for (int tick = 0; tick < 80; tick++) {
            var result = WallCrawlPhysics.solve(velocity, NORTH, gap, Input.NONE, CONFIG, 1);
            assertTrue(result.valid());
            velocity = result.velocity();
            double change = velocity.dot(NORTH);
            assertTrue(aboveTarget ? change <= EPSILON : change >= -EPSILON);
            gap += change;
            assertTrue(aboveTarget ? gap >= CONFIG.surfaceDistance() - EPSILON : gap <= CONFIG.surfaceDistance() + EPSILON);
        }
        assertEquals(CONFIG.surfaceDistance(), gap, 0.01);
        assertVector(Vec3.ZERO, velocity);
    }

    private static void assertInvalid(WallCrawlPhysics.Result result) {
        assertFalse(result.valid());
        assertEquals(Vec3.ZERO, result.velocity());
        assertTrue(result.velocity().isFinite());
    }

    private static void assertVector(Vec3 expected, Vec3 actual) {
        assertEquals(expected.x(), actual.x(), EPSILON);
        assertEquals(expected.y(), actual.y(), EPSILON);
        assertEquals(expected.z(), actual.z(), EPSILON);
    }
}
