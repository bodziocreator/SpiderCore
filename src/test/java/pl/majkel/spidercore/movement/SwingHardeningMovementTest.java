package pl.majkel.spidercore.movement;

import java.util.UUID;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;
import pl.majkel.spidercore.physics.PhysicsConfig;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebAnchor;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SwingHardeningMovementTest {
    @Test
    void freshNativeKnockbackTakesPriorityOverThePreviousDirection() {
        var oldCorrection = new Vec3(0.25, 0, 0);
        var impulse = new Vec3(-0.45, 0.1, 0.3);
        var displacement = new Vec3(0.28, 0, 0);
        assertEquals(impulse, SwingController.estimateMovement(impulse, displacement, oldCorrection));
        assertEquals(new Vec3(-0.2, 0.1, 0.16), SwingController.estimateMovement(
                new Vec3(0.24, 0.1, 0), new Vec3(-0.2, 0, 0.16), oldCorrection));
    }

    @Test
    void repeatedAnchorSwitchesLeaveOnlyTheLatestSession() {
        var manager = new SwingSessionManager();
        var config = new PhysicsConfig(4, 32, 1.65, 0.05);
        UUID world = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        SwingSession previous = null;
        for (int tick = 0; tick < 100; tick++) {
            var anchor = new WebAnchor(world, tick, 80, 0, BlockFace.DOWN, new Vec3(tick, 80, 0), "minecraft:stone");
            var session = new SwingSession(player, anchor, new Vec3(tick, 70, 0), config, 1, tick);
            manager.attach(session);
            if (previous != null) {
                assertEquals(SwingState.ENDED, previous.state());
            }
            assertEquals(1, manager.size());
            assertEquals(10, session.ropeLength);
            previous = session;
        }
        manager.end(player);
        assertEquals(SwingState.ENDED, previous.state());
        assertEquals(0, manager.size());
    }
}
