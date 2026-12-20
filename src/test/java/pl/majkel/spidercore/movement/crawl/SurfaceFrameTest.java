package pl.majkel.spidercore.movement.crawl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import pl.majkel.spidercore.physics.Vec3;

final class SurfaceFrameTest {
    private static final double EPSILON = 1.0e-9;
    private static final Vec3 NORTH = new Vec3(0, 0, -1);
    private static final Vec3 EAST = new Vec3(1, 0, 0);
    private static final Vec3 SOUTH = new Vec3(0, 0, 1);
    private static final Vec3 WEST = new Vec3(-1, 0, 0);
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Vec3 DOWN = new Vec3(0, -1, 0);

    @Test
    void ceilingUsesProjectedHeadingAndAnUpsideDownRightAxis() {
        var frame = SurfaceFrame.create(DOWN, new Vec3(0, .3, 5));
        assertVector(SOUTH, frame.tangentUp());
        assertVector(EAST, frame.tangentRight());
        assertOrthonormal(frame);
    }

    @Test
    void wallToWallTransportsControlsAndVelocityAcrossAllFourCorners() {
        SurfaceFrame frame = SurfaceFrame.wall(NORTH);
        Vec3 velocity = frame.tangentUp().multiply(.11).add(frame.tangentRight().multiply(.18));
        Vec3 originalVelocity = velocity;
        for (Vec3 next : new Vec3[]{EAST, SOUTH, WEST, NORTH}) {
            Vec3 previousNormal = frame.normal();
            frame = frame.transportTo(next);
            velocity = frame.transportVelocity(velocity);
            assertVector(previousNormal, frame.previousNormal());
            assertVector(next, frame.normal());
            assertVector(UP, frame.tangentUp());
            assertEquals(.11, velocity.dot(frame.tangentUp()), EPSILON);
            assertEquals(.18, velocity.dot(frame.tangentRight()), EPSILON);
            assertEquals(Math.PI / 2, frame.transitionAngleRadians(), EPSILON);
            assertEquals(0, velocity.dot(next), EPSILON);
            assertEquals(originalVelocity.length(), velocity.length(), EPSILON);
        }
        assertVector(originalVelocity, velocity);
    }

    @Test
    void transportsClimbingToForwardMotionOnTheCeilingAndBack() {
        var wall = SurfaceFrame.wall(NORTH);
        var ceiling = wall.transportTo(DOWN);
        assertVector(NORTH, ceiling.tangentUp());
        assertVector(WEST, ceiling.tangentRight());
        assertVector(NORTH.multiply(.22), ceiling.transportVelocity(UP.multiply(.22).add(NORTH.multiply(.08))));
        assertVector(new Vec3(0, -Math.sqrt(.5), -Math.sqrt(.5)), ceiling.normalAt(.5));
        assertVector(NORTH, ceiling.normalAt(0));
        assertVector(DOWN, ceiling.normalAt(1));
        var restoredWall = ceiling.transportTo(NORTH);
        assertVector(UP, restoredWall.tangentUp());
        assertVector(WEST, restoredWall.tangentRight());
        assertVector(UP.multiply(.22), restoredWall.transportVelocity(NORTH.multiply(.22)));
        assertOrthonormal(restoredWall);
    }

    @Test
    void identicalAndAlmostParallelNormalsKeepTheOriginalControls() {
        var wall = SurfaceFrame.wall(NORTH);
        var same = wall.transportTo(NORTH.multiply(15));
        assertEquals(0, same.transitionAngleRadians(), EPSILON);
        assertVector(wall.tangentUp(), same.tangentUp());
        assertVector(wall.tangentRight(), same.tangentRight());
        var nearly = wall.transportTo(new Vec3(1.0e-8, 0, -1));
        assertTrue(nearly.transitionAngleRadians() < 1.0e-7);
        assertTrue(wall.tangentRight().dot(nearly.tangentRight()) > .999999);
        assertOrthonormal(nearly);
    }

    @Test
    void antiparallelTransportKeepsForwardAndUsesADeterministicHalfTurn() {
        var reversed = SurfaceFrame.wall(NORTH).transportTo(SOUTH);
        assertEquals(Math.PI, reversed.transitionAngleRadians(), EPSILON);
        assertVector(UP, reversed.tangentUp());
        assertVector(EAST, reversed.tangentRight());
        assertVector(EAST.multiply(.21), reversed.transportVelocity(WEST.multiply(.21)));
        assertOrthonormal(reversed);
    }

    @Test
    void invalidDirectionsAndProgressCannotIntroduceNanOrInfinity() {
        var frame = SurfaceFrame.wall(NORTH);
        assertThrows(IllegalArgumentException.class, () -> frame.transportTo(Vec3.ZERO));
        assertThrows(IllegalArgumentException.class, () -> frame.transportTo(new Vec3(Double.NaN, 0, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> SurfaceFrame.create(NORTH, new Vec3(0, Double.POSITIVE_INFINITY, 0)));
        assertThrows(IllegalArgumentException.class, () -> frame.normalAt(Double.NaN));
        assertEquals(Vec3.ZERO, frame.transportVelocity(new Vec3(Double.MAX_VALUE, Double.MAX_VALUE, 0)));
        assertEquals(Vec3.ZERO, frame.transportVelocity(new Vec3(Double.NEGATIVE_INFINITY, 0, 0)));
        assertOrthonormal(SurfaceFrame.create(new Vec3(Double.MAX_VALUE, Double.MAX_VALUE, 0), UP));
        assertOrthonormal(SurfaceFrame.create(DOWN, UP));
    }

    @Test
    void solverContinuesTheTransportedMomentumWithoutBrakingAtTheCeiling() {
        var config = WallCrawlConfig.defaults();
        var ceiling = SurfaceFrame.wall(NORTH).transportTo(DOWN);
        var forward = new WallCrawlPhysics.Input(true, false, false, false, false, false);
        Vec3 velocity = ceiling.transportVelocity(UP.multiply(config.normalSpeed()));
        for (int tick = 0; tick < 60; tick++) {
            var result = WallCrawlPhysics.solve(velocity, ceiling, config.surfaceDistance(), forward, config, 1);
            assertTrue(result.valid());
            velocity = result.velocity();
            assertVector(ceiling.tangentUp().multiply(config.normalSpeed()), velocity);
        }
    }

    @Test
    void solverClosesTheGapTowardTheCeilingAndThenRests() {
        var config = WallCrawlConfig.defaults();
        var ceiling = SurfaceFrame.create(DOWN, SOUTH);
        Vec3 velocity = Vec3.ZERO;
        double gap = .9;
        for (int tick = 0; tick < 100; tick++) {
            var result = WallCrawlPhysics.solve(velocity, ceiling, gap, WallCrawlPhysics.Input.NONE, config, 1);
            assertTrue(result.valid());
            velocity = result.velocity();
            assertTrue(velocity.y() >= 0);
            gap += velocity.dot(DOWN);
        }
        assertEquals(config.surfaceDistance(), gap, .01);
        assertEquals(0, velocity.length(), EPSILON);
    }

    private static void assertOrthonormal(SurfaceFrame frame) {
        assertEquals(1, frame.normal().length(), EPSILON);
        assertEquals(1, frame.tangentUp().length(), EPSILON);
        assertEquals(1, frame.tangentRight().length(), EPSILON);
        assertEquals(0, frame.normal().dot(frame.tangentUp()), EPSILON);
        assertEquals(0, frame.normal().dot(frame.tangentRight()), EPSILON);
        assertEquals(0, frame.tangentRight().dot(frame.tangentUp()), EPSILON);
    }

    private static void assertVector(Vec3 expected, Vec3 actual) {
        assertEquals(expected.x(), actual.x(), EPSILON);
        assertEquals(expected.y(), actual.y(), EPSILON);
        assertEquals(expected.z(), actual.z(), EPSILON);
    }
}
