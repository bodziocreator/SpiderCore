package pl.majkel.spidercore.web.zip;

import java.util.LinkedHashMap;
import java.util.function.BiPredicate;
import pl.majkel.spidercore.movement.crawl.LedgeProbe;
import pl.majkel.spidercore.movement.crawl.WallCrawlSurfaceDetector;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.IntSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import pl.majkel.spidercore.config.Settings;
import pl.majkel.spidercore.movement.MovementModeManager;
import pl.majkel.spidercore.movement.MovementModeManager.Mode;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebAnchor;
import pl.majkel.spidercore.web.WebRayTracer;
import pl.majkel.spidercore.web.WebVisualService;

/** Adapter between the pure steering model and the central movement tick. */
final class WebZipController {
    private static final double PACKET_STEP = 1.0 / 8_000;

    private final Server server;
    private final LedgeProbe ledges;
    private BiPredicate<Player, WebAnchor> run = (player, anchor) -> false;

    void onRun(BiPredicate<Player, WebAnchor> run) { this.run = run; }
    private final Logger logger;
    private final MovementModeManager ownership;
    private final WebRayTracer tracer;
    private final WebVisualService visuals;
    private final WebZipPhysics physics = new WebZipPhysics();
    private final Map<UUID, WebZipSession> sessions = new LinkedHashMap<>();
    private final WebZipTrace trace = WebZipTrace.configured();
    private long physicsNanos;
    private long controllerNanos;
    private long visualNanos;
    private int particles;
    private int started;
    private int completed;
    private int cancelled;
    private int unexpected;
    private int failures;
    private int renderOffset;
    private boolean visualFailureLogged;
    private BiConsumer<Player, WebAnchor> arrival = (player, anchor) -> {};

    WebZipController(Server server, Logger logger, MovementModeManager ownership, WebRayTracer tracer,
                     WebVisualService visuals) {
        this.server = server;
        this.ledges = new LedgeProbe(new WallCrawlSurfaceDetector(tracer));
        this.logger = logger;
        this.ownership = ownership;
        this.tracer = tracer;
        this.visuals = visuals;
    }

    void start(Player player, WebZipTarget target, WebZipConfig config, Settings.WebSwing rendering, int tick) {
        UUID id = player.getUniqueId();
        var session = new WebZipSession(id, target, config, position(player), vec(player.getVelocity()), tick);
        ownership.input().begin(player);
        ownership.claim(id, Mode.WEB_ZIP, this::cancel);
        cancelSession(sessions.put(id, session));
        started++;
        emit(() -> visuals.shot(player, target.anchor(), rendering.particleSpacing(), rendering.maxParticlesPerPlayer()));
    }

    boolean cancel(UUID id) {
        ownership.release(id, Mode.WEB_ZIP);
        return cancelSession(sessions.remove(id));
    }

    boolean release(Player player, Settings.WebSwing rendering) {
        var session = sessions.get(player.getUniqueId());
        if (!cancel(player.getUniqueId())) {
            return false;
        }
        ownership.input().blockCapture(player.getUniqueId(), server.getCurrentTick());
        emit(() -> visuals.release(player, session.target.anchor(), rendering.maxParticlesPerPlayer()));
        return true;
    }

    private boolean cancelSession(WebZipSession session) {
        if (session == null) {
            return false;
        }
        session.state = WebZipSession.State.CANCELLED;
        cancelled++;
        return true;
    }

    void close() {
        cancelAll();
        if (trace != null) {
            trace.write(logger);
        }
    }

    private void cancelAll() {
        for (UUID id : List.copyOf(sessions.keySet())) {
            cancel(id);
        }
    }

    void tick(int tick, boolean enabled, Settings.WebSwing rendering) {
        tick(tick, enabled, rendering, Settings.Traversal.DEFAULT);
    }

    void tick(int tick, boolean enabled, Settings.WebSwing rendering, Settings.Traversal traversal) {
        if (sessions.isEmpty()) {
            return;
        }
        long start = System.nanoTime();
        long previousPhysics = physicsNanos;
        long previousVisual = visualNanos;
        try {
            if (!enabled) {
                cancelAll();
                return;
            }
            var current = List.copyOf(sessions.values());
            boolean draw = tick % rendering.visualUpdateInterval() == 0;
            int offset = draw ? Math.floorMod(renderOffset, current.size()) : 0;
            for (int index = 0; index < current.size(); index++) {
                int slot = (offset + index) % current.size();
                var session = current.get(slot);
                try {
                    Player player = server.getPlayer(session.playerId);
                    if (player == null || !MovementModeManager.canControl(player) || ownership.mode(session.playerId) != Mode.WEB_ZIP
                            || !session.target.isValid(player, tracer)) {
                        abort(session.playerId);
                        continue;
                    }
                    if (update(player, session, tick, rendering, traversal) && draw && visuals.hasBudget()) {
                        renderOffset = slot + 1;
                        emit(() -> visuals.rope(player, session.target.anchor(), rendering.particleSpacing(),
                                rendering.maxParticlesPerPlayer()));
                    }
                } catch (RuntimeException failure) {
                    failures++;
                    abort(session.playerId);
                    logger.log(Level.WARNING, "Could not update Web Zip for " + session.playerId, failure);
                }
            }
        } finally {
            controllerNanos += Math.max(0, System.nanoTime() - start
                    - (physicsNanos - previousPhysics) - (visualNanos - previousVisual));
        }
    }

    @SuppressWarnings("deprecation") // The client-reported ground flag is only a friction hint.
    private boolean update(Player player, WebZipSession session, int tick, Settings.WebSwing rendering, Settings.Traversal traversal) {
        int elapsed = tick - session.lastTick;
        if (elapsed <= 0) {
            return true;
        }
        if (tick - session.startTick >= session.config.maxDurationTicks()) {
            abort(session.playerId);
            return false;
        }
        Vec3 position = position(player);
        Vec3 nativeVelocity = vec(player.getVelocity());
        Vec3 measured = position.subtract(session.lastPosition);
        Vec3 motion = estimateMotion(session, nativeVelocity, measured, elapsed, player.isOnGround());
        var input = ownership.input().take(player);
        if (input.jumpPressed()) session.jumpTick = tick;
        Vec3 remaining = session.target.destination().subtract(position);
        if (tryPointLaunch(player, session, tick, rendering, traversal, position, remaining, motion, input.look())) {
            return false;
        }
        if (input.keys().isSprint() && !input.keys().isSneak() && remaining.length() <= 1.6
                && run.test(player, session.target.anchor())) return false;
        session.lastTick = tick;
        session.lastPosition = position;
        double nativeDownwardAcceleration = player.hasGravity() && !player.isInWater() ? 0.08 : 0;
        long start = System.nanoTime();
        var result = physics.step(position, motion, session.target.destination(), session.config, 1,
                nativeDownwardAcceleration);
        physicsNanos += System.nanoTime() - start;
        if (result.phase() == WebZipPhysics.Phase.ARRIVED) {
            complete(session);
            emit(() -> visuals.arrival(player, session.target.anchor(), rendering.maxParticlesPerPlayer()));
            arrival.accept(player, session.target.anchor());
            return false;
        }
        if (result.phase() == WebZipPhysics.Phase.INVALID || !session.observe(result.distance(), elapsed, tick, measured)) {
            abort(session.playerId);
            return false;
        }
        session.state = switch (result.phase()) {
            case CRUISING -> WebZipSession.State.CRUISING;
            case BRAKING -> WebZipSession.State.BRAKING;
            default -> WebZipSession.State.ACCELERATING;
        };
        Vec3 next = result.velocity();
        if (!WebZipTarget.pathChunksLoaded(player, next.multiply(2))) {
            abort(session.playerId);
            return false;
        }
        boolean refreshCruise = result.phase() == WebZipPhysics.Phase.CRUISING && measured.length() >= 0.025
                && measured.length() + 0.08 < next.length();
        if (refreshCruise || next.subtract(motion).length() >= PACKET_STEP
                || next.subtract(nativeVelocity).length() >= PACKET_STEP) {
            player.setVelocity(new Vector(next.x(), next.y(), next.z()));
            session.lastCorrection = next;
        }
        return true;
    }

    private boolean tryPointLaunch(Player player, WebZipSession session, int tick, Settings.WebSwing rendering,
                                   Settings.Traversal traversal, Vec3 position, Vec3 remaining, Vec3 motion, Vec3 look) {
        Settings.Point point = traversal.point();
        UUID id = session.playerId;
        if (session.jumpTick == null || tick - session.jumpTick > point.buffer()
                || !ownership.input().pointReady(id, tick, point.cooldown())
                || ownership.input().protectedImpulse(player)
                || !PointLaunchPhysics.window(remaining, motion, point)) {
            return false;
        }

        // Geometrię dachu sprawdzamy tylko przy aktywnym oknie wybicia.
        double margin = traversal.climb().headroom();
        var edge = ledges.find(player, session.target.anchor(), margin);
        if (edge == null) return false;

        Vec3 toRoof = edge.landing().subtract(position);
        Vec3 impulse = PointLaunchPhysics.launch(motion, look, edge.inward(), toRoof, point);
        if (!ledges.launchClear(player, edge, impulse, margin)) return false;

        complete(session);
        ownership.input().pointLaunched(id, tick);
        player.setVelocity(new Vector(impulse.x(), impulse.y(), impulse.z()));
        emit(() -> visuals.arrival(player, session.target.anchor(), rendering.maxParticlesPerPlayer()));
        return true;
    }

    private void complete(WebZipSession session) {
        session.state = WebZipSession.State.COMPLETED;
        sessions.remove(session.playerId);
        ownership.release(session.playerId, Mode.WEB_ZIP);
        completed++;
    }

    private static Vec3 estimateMotion(WebZipSession session, Vec3 velocity, Vec3 measured, int elapsed,
                                       boolean grounded) {
        if (elapsed != 1 || !measured.isFinite() || measured.length() > 4) {
            return velocity;
        }
        if (session.lastCorrection == null) {
            // Component-wise handoff from Swing. A nonzero Y alone does not capture client strafe.
            boolean horizontal = Math.hypot(velocity.x(), velocity.z()) < PACKET_STEP;
            return new Vec3(horizontal ? measured.x() : velocity.x(),
                    Math.abs(velocity.y()) < PACKET_STEP ? measured.y() : velocity.y(),
                    horizontal ? measured.z() : velocity.z());
        }
        Vec3 command = session.lastCorrection;
        if (grounded && trackingHorizontalCommand(velocity, command) && trackingHorizontalCommand(measured, command)) {
            // Paper exposes post-friction motion on the ground. Keep the prior horizontal
            // command as the ramp state when the observed direction still follows that command.
            return new Vec3(command.x(), velocity.y(), command.z());
        }
        // A fresh server impulse takes priority. A missing move packet or same-direction
        // friction is not evidence that the previous authoritative command vanished.
        double commandedSpeed = velocity.length();
        double observedSpeed = measured.length();
        if (velocity.subtract(command).length() >= 0.015 || observedSpeed < 0.025) {
            return velocity;
        }
        return observedSpeed > 1.2 * commandedSpeed
                || velocity.dot(measured) < 0.5 * commandedSpeed * observedSpeed ? measured : velocity;
    }

    private static boolean trackingHorizontalCommand(Vec3 observed, Vec3 command) {
        double commandSpeed = Math.hypot(command.x(), command.z());
        double observedSpeed = Math.hypot(observed.x(), observed.z());
        double alignment = observed.x() * command.x() + observed.z() * command.z();
        return commandSpeed >= 0.025 && observedSpeed <= commandSpeed * 1.12
                && (observedSpeed < 0.025 || alignment >= 0.85 * commandSpeed * observedSpeed);
    }

    private void abort(UUID id) {
        if (cancel(id)) {
            unexpected++;
        }
    }

    private void emit(IntSupplier effect) {
        long start = System.nanoTime();
        try {
            particles += effect.getAsInt();
        } catch (RuntimeException failure) {
            failures++;
            if (!visualFailureLogged) {
                visualFailureLogged = true;
                logger.log(Level.WARNING, "Could not render a Web Zip effect", failure);
            }
        } finally {
            visualNanos += System.nanoTime() - start;
        }
    }

    void sample(int tick, double paperMillis) {
        if (trace != null) {
            trace.sample(tick, sessions.size(), controllerNanos, physicsNanos, visualNanos, particles,
                    failures, unexpected, paperMillis, started, completed, cancelled);
        }
        controllerNanos = physicsNanos = visualNanos = 0;
        particles = started = completed = cancelled = unexpected = failures = 0;
    }

    void onArrival(BiConsumer<Player, WebAnchor> arrival) { this.arrival = arrival; }

    int size() {
        return sessions.size();
    }


    private static Vec3 position(Player player) {
        var location = player.getLocation();
        return new Vec3(location.getX(), location.getY(), location.getZ());
    }

    private static Vec3 vec(Vector vector) {
        return new Vec3(vector.getX(), vector.getY(), vector.getZ());
    }
}
