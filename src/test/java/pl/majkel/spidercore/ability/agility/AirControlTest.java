package pl.majkel.spidercore.ability.agility;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.bukkit.Input;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

class AirControlTest {
    @Test
    void diagonalInputDoesNotMultiplyAcceleration() {
        var input = mock(Input.class);
        when(input.isForward()).thenReturn(true);
        when(input.isLeft()).thenReturn(true);
        Vector result = AirControl.steer(new Vector(0, -.2, 0), input, 0, .035);
        assertEquals(.035, Math.hypot(result.getX(), result.getZ()), 1e-12);
        assertEquals(-.2, result.getY());
    }

    @Test
    void existingMomentumIsPreservedAboveTheSteeringLimit() {
        var input = mock(Input.class);
        when(input.isForward()).thenReturn(true);
        var velocity = new Vector(.2, .5, .61);
        assertSame(velocity, AirControl.steer(velocity, input, 0, .035));
    }

    @Test
    void additionCannotExceedTheHorizontalSpeedLimit() {
        var input = mock(Input.class);
        when(input.isForward()).thenReturn(true);
        Vector result = AirControl.steer(new Vector(0, 0, .59), input, 0, .035);
        assertEquals(AirControl.MAX_HORIZONTAL_SPEED, result.getZ(), 1e-12);
    }
}
