package pl.majkel.spidercore.movement;

import java.util.UUID;
import pl.majkel.spidercore.physics.PhysicsConfig;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebAnchor;

final class SwingSession {
    final UUID playerId;
    final WebAnchor anchor;
    double ropeLength;
    boolean transfer = true;
    double entryLimit;
    final PhysicsConfig physics;
    final int physicsInterval;
    final int startedAtTick;
    private SwingState state = SwingState.ATTACHED;
    Vec3 lastPosition;
    int lastPositionTick;
    int lastPhysicsTick;
    Vec3 lastCorrection;
    int lastCorrectionTick;
    int overstretchTicks;

    SwingSession(UUID playerId, WebAnchor anchor, Vec3 position, PhysicsConfig physics, int physicsInterval, int tick) {
        this.playerId = playerId;
        this.anchor = anchor;
        this.ropeLength = physics.clampRopeLength(position.subtract(anchor.position()).length());
        this.physics = physics;
        this.physicsInterval = physicsInterval;
        this.startedAtTick = tick;
        lastPosition = position;
        lastPositionTick = tick;
        lastPhysicsTick = tick - physicsInterval;
    }

    SwingState state() {
        return state;
    }

    void release() {
        if (state == SwingState.ATTACHED) {
            state = SwingState.RELEASING;
        }
    }

    void end() {
        state = SwingState.ENDED;
    }
}
