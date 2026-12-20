package pl.majkel.spidercore.web.zip;

import java.util.UUID;
import pl.majkel.spidercore.physics.Vec3;

final class WebZipSession {
    enum State { ACCELERATING, CRUISING, BRAKING, COMPLETED, CANCELLED }

    final UUID playerId;
    final WebZipTarget target;
    final WebZipConfig config;
    final Vec3 initialVelocity;
    final int startTick;
    Vec3 lastPosition;
    Vec3 lastCorrection;
    int lastTick;
    int stalledTicks;
    Integer jumpTick;
    double distance;
    private double bestDistance;
    private final int turnGrace;
    State state = State.ACCELERATING;

    WebZipSession(UUID playerId, WebZipTarget target, WebZipConfig config, Vec3 position, Vec3 velocity, int tick) {
        this.playerId = playerId;
        this.target = target;
        this.config = config;
        initialVelocity = velocity;
        startTick = tick;
        lastTick = tick;
        lastPosition = position;
        distance = bestDistance = position.subtract(target.destination()).length();
        turnGrace = Math.min(20, (int) Math.ceil(velocity.length() / Math.min(config.maxAcceleration(),
                config.maxDeceleration())));
    }

    boolean observe(double currentDistance, int elapsed, int tick, Vec3 displacement) {
        distance = currentDistance;
        boolean turning = tick - startTick <= turnGrace && displacement.length() > 0.025;
        if (turning || bestDistance - currentDistance >= 0.025) {
            bestDistance = currentDistance;
            stalledTicks = 0;
        } else {
            stalledTicks += elapsed;
        }
        return stalledTicks < config.stuckTimeoutTicks();
    }
}
