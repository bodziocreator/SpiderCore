package pl.majkel.spidercore.movement;

import java.util.UUID;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;
import pl.majkel.spidercore.physics.PhysicsConfig;
import pl.majkel.spidercore.physics.SwingPhysics;
import pl.majkel.spidercore.physics.SwingPhysicsInput;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebAnchor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SwingSessionManagerTest {
    private final UUID playerId = UUID.randomUUID();
    private final WebAnchor anchor = new WebAnchor(UUID.randomUUID(), 0, 0, 0, BlockFace.EAST, Vec3.ZERO, "minecraft:stone");
    private final PhysicsConfig config = new PhysicsConfig(4, 32, 1.65, 0.05);

    @Test
    void replacesExistingSessionAndClampsTheNewRopeLength() {
        var sessions = new SwingSessionManager();
        var first = session(new Vec3(1, 0, 0));
        var second = session(new Vec3(40, 0, 0));
        sessions.attach(first);
        assertEquals(4.0, first.ropeLength);
        sessions.attach(second);
        assertEquals(32.0, second.ropeLength);
        assertEquals(SwingState.ENDED, first.state());
        assertEquals(SwingState.ATTACHED, sessions.state(playerId));
        assertEquals(1, sessions.size());
    }

    @Test
    void releaseRemovesConstraintAndLeavesTheLastSolvedVelocityAvailable() {
        var sessions = new SwingSessionManager();
        var position = new Vec3(4, 0, 0);
        var session = session(position);
        sessions.attach(session);
        var solver = new SwingPhysics();
        Vec3 velocity = solver.solve(new SwingPhysicsInput(anchor.position(), position,
                new Vec3(0.3, 0.4, 0), session.ropeLength, config)).velocity();

        assertSame(session, sessions.release(playerId));
        assertEquals(SwingState.RELEASING, session.state());
        session.end();
        assertEquals(SwingState.ENDED, session.state());
        assertEquals(SwingState.IDLE, sessions.state(playerId));
        assertNull(sessions.release(playerId));
        assertEquals(new Vec3(0, 0.4, 0), velocity);
    }

    @Test
    void shutdownEndsEverySession() {
        var sessions = new SwingSessionManager();
        var first = session(new Vec3(4, 0, 0));
        var second = new SwingSession(UUID.randomUUID(), anchor, new Vec3(5, 0, 0), config, 1, 10);
        sessions.attach(first);
        sessions.attach(second);
        sessions.endAll();

        assertEquals(0, sessions.size());
        assertEquals(SwingState.ENDED, first.state());
        assertEquals(SwingState.ENDED, second.state());
    }

    @Test
    void onlyUsesObservedAxesWhenNativeVelocityIsMissing() {
        Vec3 displacement = new Vec3(0.4, -0.5, 0.1);
        Vec3 nativeVelocity = new Vec3(0, -0.2, 0);
        assertEquals(new Vec3(0.4, -0.2, 0.1), SwingController.withObservedMovement(nativeVelocity, displacement));
        assertSame(nativeVelocity, SwingController.withObservedMovement(nativeVelocity, new Vec3(200, 0, 0)));
    }

    @Test
    void appliesAZeroRadialCorrectionEvenWhenBukkitAlreadyReportsZeroVelocity() {
        Vec3 observed = SwingController.withObservedMovement(Vec3.ZERO, new Vec3(0.2, 0, 0));
        var result = new SwingPhysics().solve(
                new SwingPhysicsInput(Vec3.ZERO, new Vec3(4, 0, 0), observed, 4, config));
        assertEquals(Vec3.ZERO, result.velocity());
        assertTrue(SwingController.requiresVelocityWrite(observed, result.velocity(), result.changed()));
    }

    @Test
    void distinguishesAStationaryHangFromOrdinarySwingingOrSlack() {
        var hanging = new Vec3(0, -6, 0);
        assertTrue(SwingController.isStationaryHang(hanging, Vec3.ZERO, 0.05));
        assertFalse(SwingController.isStationaryHang(hanging, new Vec3(0.25, 0, 0), 0.05));
        assertFalse(SwingController.isStationaryHang(hanging, new Vec3(0, -0.15, 0), 0.05));
        assertFalse(SwingController.isStationaryHang(hanging, Vec3.ZERO, -0.5));
        assertFalse(SwingController.isStationaryHang(new Vec3(5, -4, 0), Vec3.ZERO, 0.05));
    }

    private SwingSession session(Vec3 position) {
        return new SwingSession(playerId, anchor, position, config, 1, 10);
    }
}
