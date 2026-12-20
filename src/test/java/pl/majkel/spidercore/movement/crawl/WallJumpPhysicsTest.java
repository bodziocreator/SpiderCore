package pl.majkel.spidercore.movement.crawl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import pl.majkel.spidercore.physics.Vec3;

final class WallJumpPhysicsTest {
    private static final Vec3 NORTH = new Vec3(0, 0, -1);
    private static final double EPSILON = 1.0e-9;

    @Test
    void launchesUpAndOutAndPreservesSixtyPercentOfTangentMomentum() {
        Vec3 launch = WallJumpPhysics.launch(new Vec3(-.2, .1, .3), NORTH, .45, .42, 1.35);
        assertEquals(-.12, launch.x(), EPSILON);
        assertEquals(.48, launch.y(), EPSILON);
        assertEquals(-.45, launch.z(), EPSILON);
    }

    @Test
    void downwardsMomentumCannotCancelTheUpwardImpulse() {
        Vec3 launch = WallJumpPhysics.launch(new Vec3(.8, -8, 2), NORTH, .45, .42, 1.35);
        assertEquals(.21, launch.y(), EPSILON);
        assertTrue(launch.dot(NORTH) > 0);
    }

    @Test
    void capsTheTotalVelocityWithoutLosingTheEscapeDirection() {
        Vec3 launch = WallJumpPhysics.launch(new Vec3(10, 5, 0), NORTH, .45, .42, 1.35);
        assertEquals(1.35, launch.length(), EPSILON);
        assertTrue(launch.dot(NORTH) > 0);
        assertTrue(launch.y() > 0);
    }

    @Test
    void ceilingAndNonFiniteInputsNeverProduceAnImpulse() {
        assertEquals(Vec3.ZERO, WallJumpPhysics.launch(Vec3.ZERO, new Vec3(0, -1, 0), .45, .42, 1.35));
        assertEquals(Vec3.ZERO, WallJumpPhysics.launch(Vec3.ZERO, NORTH, Double.NaN, .42, 1.35));
        assertEquals(Vec3.ZERO, WallJumpPhysics.launch(Vec3.ZERO, NORTH, .45, .42, Double.POSITIVE_INFINITY));
        assertEquals(Vec3.ZERO, WallJumpPhysics.launch(new Vec3(0, Double.NaN, 0), NORTH, .45, .42, 1.35));
    }
}
