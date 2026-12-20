package pl.majkel.spidercore.movement.crawl;

import pl.majkel.spidercore.physics.Vec3;

final class TraversalStep {
    final SurfaceTransitionSolver.Route route;
    final SurfaceFrame destinationFrame;
    final Vec3 transferredVelocity;
    final int startTick;
    int waypoint;
    double speed;
    Vec3 segmentOrigin;

    TraversalStep(SurfaceTransitionSolver.Route route, SurfaceFrame frame, Vec3 velocity, Vec3 center, int tick) {
        this.route = route;
        destinationFrame = frame.transportTo(route.target().normal());
        transferredVelocity = destinationFrame.transportVelocity(velocity);
        startTick = tick;
        speed = Math.max(.025, velocity.length());
        segmentOrigin = center;
    }
}
