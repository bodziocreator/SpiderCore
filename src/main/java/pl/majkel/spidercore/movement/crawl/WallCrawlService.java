package pl.majkel.spidercore.movement.crawl;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Input;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import pl.majkel.spidercore.config.ConfigManager;
import pl.majkel.spidercore.core.SpiderModule;
import pl.majkel.spidercore.movement.MovementModeManager;
import pl.majkel.spidercore.movement.MovementModeManager.Mode;
import pl.majkel.spidercore.movement.SwingFlightGuard;
import pl.majkel.spidercore.movement.MovementInput;
import pl.majkel.spidercore.config.Settings;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebRayTracer;
import pl.majkel.spidercore.web.WebAnchor;
import pl.majkel.spidercore.web.WebVisualService;

/** Runs only on the common Paper movement tick and its input/lifecycle callbacks. */
public final class WallCrawlService implements SpiderModule, Listener {
    private static final double DEPARTURE_GAP = .65;
    private static final double WAYPOINT_TOLERANCE = .035;
    private static final double EDGE_PROBE_MARGIN = .10;
    public enum Toggle { ENABLED, DISABLED, UNAVAILABLE }

    private final JavaPlugin plugin;
    private final ConfigManager config;
    private final MovementModeManager ownership;
    private final LedgeProbe ledges;
    private final WallCrawlSurfaceDetector detector;
    private final SurfaceTransitionSolver transitionsSolver;
    private final WebVisualService visuals;
    private final SwingFlightGuard flight;
    private final Set<UUID> armed = new java.util.HashSet<>();
    private final Map<UUID, ReattachLock> reattach = new HashMap<>();
    private final Map<UUID, Integer> lastJump = new HashMap<>();
    private final Map<UUID, WallCrawlSession> sessions = new LinkedHashMap<>();
    private final WallCrawlTrace trace = WallCrawlTrace.configured();
    private long controllerNanos;
    private long physicsNanos;
    private long surfaceNanos;
    private long transitionNanos;
    private long visualNanos;
    private int particles;
    private int failures;
    private int unexpected;
    private int transitions;
    private int failedTransitions;
    private boolean visualFailureLogged;

    public WallCrawlService(JavaPlugin plugin, ConfigManager config, MovementModeManager ownership,
                            WebRayTracer tracer, WebVisualService visuals, SwingFlightGuard flight) {
        this.plugin = plugin;
        this.config = config;
        this.ownership = ownership;
        this.detector = new WallCrawlSurfaceDetector(tracer);
        this.ledges = new LedgeProbe(detector);
        this.transitionsSolver = new SurfaceTransitionSolver(detector);
        this.visuals = visuals;
        this.flight = flight;
    }

    @Override public String id() { return "wall-crawl"; }
    @Override public Set<String> dependencies() { return Set.of("configuration"); }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            recover(player);
        }
    }

    @Override
    public void disable() {
        HandlerList.unregisterAll(this);
        stopAll();
        if (trace != null) {
            trace.write(plugin.getLogger());
        }
    }

    public Toggle toggle(Player player) {
        UUID id = player.getUniqueId();
        if (armed.remove(id)) {
            reattach.remove(id);
            end(id, false, true);
            return Toggle.DISABLED;
        }
        if (!settings().enabled() || !player.hasPermission("spidercore.use")) {
            return Toggle.UNAVAILABLE;
        }
        reattach.remove(id);
        armed.add(id);
        return Toggle.ENABLED;
    }

    public boolean release(Player player) {
        return end(player.getUniqueId(), true, true);
    }

    public void forget(Player player) {
        UUID id = player.getUniqueId();
        armed.remove(id);
        reattach.remove(id);
        lastJump.remove(id);
        end(id, false, false);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        recover(event.getPlayer());
    }

    private void recover(Player player) {
        try {
            WallCrawlSession.recover(player);
        } finally {
            flight.recoverWallCrawl(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        forget(event.getPlayer());
    }

    public void tick(int tick) {
        if (armed.isEmpty() && sessions.isEmpty()) {
            return;
        }
        long start = System.nanoTime();
        long physicsBefore = physicsNanos;
        long surfaceBefore = surfaceNanos;
        long transitionBefore = transitionNanos;
        long visualBefore = visualNanos;
        try {
            var settings = settings();
            if (!settings.enabled()) {
                stopAll();
                return;
            }
            acquireArmedPlayers(tick, settings);
            for (var session : List.copyOf(sessions.values())) {
                safely(session.player.getUniqueId(), () -> update(session, tick, settings));
            }
        } finally {
            controllerNanos += Math.max(0, System.nanoTime() - start - (physicsNanos - physicsBefore)
                    - (surfaceNanos - surfaceBefore) - (transitionNanos - transitionBefore) - (visualNanos - visualBefore));
        }
    }

    private void acquireArmedPlayers(int tick, WallCrawlConfig settings) {
        boolean scanAll = Math.floorMod(tick, 3) == 0;
        for (UUID id : List.copyOf(armed)) {
            if (ownership.input().captureBlocked(id, tick)) continue;
            Mode mode = ownership.mode(id);
            if (mode != Mode.IDLE && mode != Mode.SWINGING) continue;
            safely(id, () -> {
                Player player = plugin.getServer().getPlayer(id);
                // Przy sprincie kontakt ze ścianą może trwać krócej niż trzy ticki.
                if (player != null && (scanAll || player.getCurrentInput().isSprint())) {
                    acquire(player, tick, settings, mode == Mode.SWINGING, null);
                }
            });
        }
    }

    public void zipArrived(Player player, WebAnchor anchor) {
        var id = player.getUniqueId();
        if (armed.contains(id) && ownership.mode(id) == Mode.IDLE) {
            safely(id, () -> acquire(player, plugin.getServer().getCurrentTick(), settings(), false, anchor));
        }
    }

    public boolean zipRun(Player player, WebAnchor anchor) {
        UUID id = player.getUniqueId();
        if (!armed.contains(id) || ownership.mode(id) != Mode.WEB_ZIP) return false;
        acquire(player, plugin.getServer().getCurrentTick(), settings(), false, anchor);
        return ownership.mode(id) == Mode.WALL_CRAWL;
    }

    private void acquire(Player player, int tick, WallCrawlConfig settings, boolean fromSwing, WebAnchor arrivedAt) {
        if (!settings.enabled() || !MovementModeManager.canControl(player) || player.isInWater()) {
            return;
        }
        UUID id = player.getUniqueId();
        ReattachLock lock = reattach.get(id);
        if (lock != null) {
            if (tick - lock.tick() < settings.reattach().cooldownTicks()) {
                return;
            }
            if (lock.surface() == null || !settings.reattach().requireSurfaceChangeOrDistance()
                    || Math.abs(lock.surface().gap(player.getBoundingBox())) >= DEPARTURE_GAP) {
                reattach.remove(id);
                lock = null;
            }
        }
        long start = System.nanoTime();
        var candidate = arrivedAt == null
                ? detector.find(player, settings.attachRange(), settings.surfaceDistance(),
                        settings.surfaces().walls(), settings.surfaces().ceilings())
                : detector.find(player, arrivedAt, settings.attachRange(), settings.surfaceDistance(),
                        settings.surfaces().walls(), settings.surfaces().ceilings());
        surfaceNanos += System.nanoTime() - start;
        if (candidate.isEmpty()) {
            return;
        }
        WallCrawlSurface surface = candidate.get();
        if ((lock != null && lock.surface().contains(surface.anchor()))
                || (fromSwing && surface.gap(player.getBoundingBox()) > settings.surfaceDistance() + .30)) {
            return;
        }
        var session = new WallCrawlSession(player, surface, tick);
        var run = config.current().abilities().traversal().run();
        boolean fromZip = ownership.mode(id) == Mode.WEB_ZIP;
        Vec3 normal = surface.normal();
        Vec3 tangent = session.velocity.subtract(normal.multiply(session.velocity.dot(normal)));
        double tangentSpeed = tangent.length();
        if (!Double.isFinite(tangentSpeed)) return;
        Vec3 intent = intent(session);
        boolean sprint = session.input.sprint() && !session.input.sneak() && intent.length() > .01;
        boolean dynamic = sprint && !surface.ceiling() && surface.gap(player.getBoundingBox()) <= .65
                && tangent.dot(intent) >= -.05 && session.velocity.dot(normal) <= .15
                && runway(session, intent, settings, run.speed());
        if (fromZip && !dynamic) return;
        if (fromSwing && !dynamic && (session.velocity.length() > settings.sprintSpeed()
                || intent.length() < .01)) return;
        if (dynamic) {
            double carried = Math.min(run.speed(), tangentSpeed * run.retention());
            session.velocity = tangentSpeed > .001 ? tangent.multiply(carried / tangentSpeed) : Vec3.ZERO;
            session.running = true;
            if (fromZip) {
                var startStep = WallCrawlPhysics.solve(session.velocity, session.frame, surface.gap(player.getBoundingBox()),
                        session.input, settings, 1, run, true);
                if (!startStep.valid() || !detector.canStep(player, startStep.velocity())
                        || detector.follow(player, surface, settings.attachRange(), startStep.velocity()).isEmpty()) return;
                session.velocity = startStep.velocity();
            }
        }
        ownership.input().begin(player);
        ownership.claim(id, Mode.WALL_CRAWL, uuid -> {
            if (end(uuid, false, true)) {
                reattach.put(uuid, new ReattachLock(null, plugin.getServer().getCurrentTick()));
            }
        });
        reattach.remove(id);
        sessions.put(id, session);
        try {
            session.attach();
            flight.update(player, true);
            // Zip has yielded before its velocity write. Swing may already have written this tick.
            if (fromZip) sendVelocity(session, session.velocity, normal);
        } catch (RuntimeException failure) {
            end(id, false, false);
            throw failure;
        }
        emit(session, true);
    }

    private void update(WallCrawlSession session, int tick, WallCrawlConfig settings) {
        var player = session.player;
        var id = player.getUniqueId();
        if (!MovementModeManager.canControl(player) || player.isInWater() || !session.worldId.equals(player.getWorld().getUID()) || player.hasGravity()
                || ownership.mode(id) != Mode.WALL_CRAWL || !allowed(session.surface, settings)) {
            lose(id);
            return;
        }
        if (session.startTick == tick) {
            return; // A previous movement mode may already have published velocity in this tick.
        }
        var frame = ownership.input().take(player);
        session.input = input(frame.keys());
        boolean jump = frame.jumpPressed();
        var dynamic = config.current().abilities().traversal();
        Vec3 feet = LedgeProbe.feet(player);
        Vec3 observed = session.lastFeet != null && tick - session.feetTick == 1
                ? feet.subtract(session.lastFeet) : null;
        session.lastFeet = feet;
        session.feetTick = tick;
        if (session.climb != null) {
            climb(session, tick, settings, dynamic.climb());
            return;
        }
        if (session.traversal != null) {
            advanceTransition(session, tick, settings);
            return;
        }
        if (session.missingTicks > 0 || tick - session.lastSurfaceCheck >= settings.surfaceCheckInterval()) {
            long start = System.nanoTime();
            var next = detector.follow(player, session.surface, settings.attachRange());
            surfaceNanos += System.nanoTime() - start;
            session.lastSurfaceCheck = tick;
            if (next.isEmpty()) {
                Vec3 normal = session.surface.normal();
                Vec3 tangent = session.velocity.subtract(normal.multiply(session.velocity.dot(normal)));
                Vec3 intent = intent(session);
                // Native travel can pass the last center sample before the next tick.
                // The solver still requires the old collision face and the same physical seam.
                if (intent.dot(tangent) > 0 && startTransition(session, tangent, intent, tick, settings)) {
                    return;
                }
                flight.update(player, false);
                session.missingTicks++;
                if (session.missingTicks >= Math.max(1, settings.detachGraceTicks())) {
                    lose(id);
                }
                return;
            }
            session.missingTicks = 0;
            session.surface = next.get();
        }
        if (jump && wallJump(session, tick, settings, frame, observed)) {
            return;
        }
        flight.update(player, true);
        double gap = session.surface.gap(player.getBoundingBox());
        long start = System.nanoTime();
        Vec3 direction = intent(session);
        boolean vertical = !session.surface.ceiling();
        boolean sprint = vertical && session.input.sprint() && !session.input.sneak() && direction.length() > .01;
        var run = dynamic.run();
        boolean open = sprint && gap <= .65 && runway(session, direction, settings, run.speed());
        boolean fast = vertical && (session.running || open);
        Vec3 previous = session.velocity;
        if (fast && observed != null && observed.length() < 1.6 && observed.dot(previous) >= 0
                && observed.length() + .15 < previous.length()) {
            previous = observed;
        }
        var result = WallCrawlPhysics.solve(previous, session.frame, gap, session.input, settings, 1,
                fast ? run : null, open);
        physicsNanos += System.nanoTime() - start;
        if (!result.valid()) {
            failures++;
            lose(id);
            return;
        }
        var velocity = result.velocity();
        Vec3 normal = session.surface.normal();
        Vec3 adhesion = normal.multiply(velocity.dot(normal));
        start = System.nanoTime();
        Vec3 tangent = velocity.subtract(adhesion);
        double tangentSpeed = tangent.length();
        session.running = vertical && (open || tangentSpeed > settings.sprintSpeed() + .001);
        if (direction.y() <= .1) session.climbBlocked = false;
        if (!session.climbBlocked && vertical && direction.y() > .1 && tangent.y() > .01 && dynamic.climb().enabled()
                && gap <= .45 && detector.canStep(player, new Vec3(0, .15, 0))) {
            var edge = ledges.find(player, session.surface.anchor(), dynamic.climb().headroom());
            if (edge != null && edge.landing().y() - feet.y() <= 1.4
                    && edge.landing().y() > feet.y() && ledges.climbClear(player, edge, dynamic.climb().headroom())) {
                session.climb = edge;
                session.climbStart = tick;
                climb(session, tick, settings, dynamic.climb());
                return;
            }
        }
        boolean hasTangent = tangentSpeed > .000125;
        Vec3 edgeProbe = hasTangent ? velocity.add(tangent.multiply(EDGE_PROBE_MARGIN / tangentSpeed)) : velocity;
        boolean supported = !hasTangent || detector.follow(player, session.surface, settings.attachRange(), edgeProbe).isPresent();
        boolean passable = detector.canStep(player, velocity);
        surfaceNanos += System.nanoTime() - start;
        Vec3 intent = intent(session);
        if ((!supported || !passable) && hasTangent && tangentSpeed > .4 && vertical) {
            // Approach the original corner solver at its established contact speed.
            tangent = tangent.multiply(.4 / tangentSpeed);
            velocity = tangent.add(adhesion);
            supported = detector.follow(player, session.surface, settings.attachRange(),
                    velocity.add(tangent.multiply(EDGE_PROBE_MARGIN / .4))).isPresent();
            passable = detector.canStep(player, velocity);
        }
        if ((!supported || !passable) && hasTangent && intent.dot(tangent) > 0
                && startTransition(session, tangent, intent, tick, settings)) {
            return;
        }
        start = System.nanoTime();
        if (!supported) {
            velocity = adhesion;
        }
        if (!passable) {
            velocity = detector.canStep(player, adhesion) ? adhesion : Vec3.ZERO;
        }
        surfaceNanos += System.nanoTime() - start;
        session.velocity = velocity;
        sendVelocity(session, velocity, normal);
        if ((tick & 7) == 0) {
            emit(session, false);
        }
    }

    private boolean startTransition(WallCrawlSession session, Vec3 tangent, Vec3 intent, int tick, WallCrawlConfig settings) {
        if (tick - session.transitionRetryTick < 0) {
            return false;
        }
        long start = System.nanoTime();
        var cfg = settings.traversal();
        var route = transitionsSolver.plan(session.player, session.surface, intent, settings.attachRange(),
                cfg.cornerTransitions() && settings.surfaces().walls(), cfg.wallToCeiling() && settings.surfaces().ceilings(),
                cfg.ceilingToWall() && settings.surfaces().walls(), cfg.maxTransitionAngle());
        if (route.isPresent()) {
            session.traversal = new TraversalStep(route.get(), session.frame, tangent,
                    WallCrawlSurfaceDetector.center(session.player), tick);
        }
        transitionNanos += System.nanoTime() - start;
        if (session.traversal == null) {
            session.transitionRetryTick = tick + 1;
            return false;
        }
        advanceTransition(session, tick, settings);
        return true;
    }

    private void advanceTransition(WallCrawlSession session, int tick, WallCrawlConfig settings) {
        long start = System.nanoTime();
        long visualBefore = visualNanos;
        try {
            var transition = session.traversal;
            var player = session.player;
            var route = transition.route;
            if (!allowed(route.target(), settings) || !transitionsSolver.valid(player, route)
                    || tick - transition.startTick > 70) {
                failTransition(session, settings);
                return;
            }
            var center = WallCrawlSurfaceDetector.center(player);
            var points = route.waypoints();
            Vec3 delta = points.get(transition.waypoint).subtract(center);
            if (delta.length() <= WAYPOINT_TOLERANCE) {
                transition.segmentOrigin = points.get(transition.waypoint++);
                if (transition.waypoint == points.size()) {
                    var support = detector.follow(player, route.target(), settings.attachRange());
                    if (support.isEmpty()) {
                        failTransition(session, settings);
                        return;
                    }
                    session.surface = support.get();
                    session.frame = transition.destinationFrame;
                    session.velocity = transition.transferredVelocity;
                    session.traversal = null;
                    transitions++;
                    emit(session, true);
                    return;
                }
                delta = points.get(transition.waypoint).subtract(center);
            }
            double targetSpeed = settings.traversal().transitionSpeed();
            transition.speed += Math.clamp(targetSpeed - transition.speed, -settings.deceleration(), settings.acceleration());
            double distance = delta.length();
            Vec3 step = distance > 0 ? delta.multiply(Math.min(distance, transition.speed) / distance) : Vec3.ZERO;
            if (distance < transition.speed && transition.waypoint + 1 < points.size()) {
                Vec3 nextLeg = points.get(transition.waypoint + 1).subtract(points.get(transition.waypoint));
                double length = nextLeg.length();
                if (length > 0) {
                    Vec3 rounded = delta.add(nextLeg.multiply(Math.min(length, transition.speed - distance) / length));
                    if (detector.canStep(player, rounded)) {
                        step = rounded;
                        transition.segmentOrigin = points.get(transition.waypoint++);
                    }
                }
            }
            if (!detector.canStep(player, step)) {
                failTransition(session, settings);
                return;
            }
            double leg = points.get(transition.waypoint).subtract(transition.segmentOrigin).length();
            double legFraction = leg == 0 ? 1 : Math.clamp(1 - distance / leg, 0, 1);
            double progress = (transition.waypoint + legFraction) / points.size();
            flight.update(player, true);
            sendVelocity(session, step, transition.destinationFrame.normalAt(progress));
        } finally {
            transitionNanos += Math.max(0, System.nanoTime() - start - (visualNanos - visualBefore));
        }
    }

    private void failTransition(WallCrawlSession session, WallCrawlConfig settings) {
        session.traversal = null;
        session.transitionRetryTick = plugin.getServer().getCurrentTick() + 6;
        failedTransitions++;
        if (detector.follow(session.player, session.surface, settings.attachRange()).isEmpty()) {
            lose(session.player.getUniqueId());
        } else {
            session.velocity = Vec3.ZERO;
            sendVelocity(session, Vec3.ZERO, session.surface.normal());
        }
    }

    private boolean runway(WallCrawlSession session, Vec3 intent, WallCrawlConfig cfg, double speed) {
        double length = intent.length();
        if (length < .01 || !Double.isFinite(length)) return false;
        Vec3 ahead = intent.multiply((speed + .35) / length);
        if (!detector.canStep(session.player, ahead)) return false;
        int steps = (int) Math.ceil(ahead.length() / .4);
        for (int i = 1; i <= steps; i++) {
            if (detector.follow(session.player, session.surface, cfg.attachRange(),
                    ahead.multiply((double) i / steps)).isEmpty()) return false;
        }
        return true;
    }

    private void climb(WallCrawlSession session, int tick, WallCrawlConfig settings, Settings.Climb cfg) {
        var p = session.player;
        var id = p.getUniqueId();
        var edge = session.climb;
        Vec3 delta = edge.landing().subtract(LedgeProbe.feet(p));
        Vec3 flat = new Vec3(delta.x(), 0, delta.z());
        boolean valid = cfg.enabled() && tick - session.climbStart < cfg.duration()
                && ledges.valid(p, edge) && ledges.climbClear(p, edge, cfg.headroom());
        if (valid && flat.length() <= .09 && delta.y() <= .04) {
            end(id, true, true);
            return;
        }
        Vec3 step = delta.y() > .025 ? new Vec3(0, Math.min(cfg.up(), delta.y()), 0)
                : flat.multiply(Math.min(1, cfg.forward() / Math.max(.001, flat.length())));
        if (!valid || !detector.canStep(p, step)) {
            session.climb = null;
            session.climbBlocked = true;
            session.running = false;
            if (detector.follow(p, session.surface, settings.attachRange()).isEmpty()) {
                end(id, true, true);
                return;
            }
            session.velocity = Vec3.ZERO;
            sendVelocity(session, Vec3.ZERO, session.surface.normal());
            return;
        }
        flight.update(p, true);
        session.velocity = step;
        sendVelocity(session, step, session.surface.normal());
    }

    private boolean wallJump(WallCrawlSession session, int tick, WallCrawlConfig settings,
                             MovementInput.Frame frame, Vec3 observed) {
        var cfg = settings.wallJump();
        var player = session.player;
        var id = player.getUniqueId();
        Integer previous = lastJump.get(id);
        if (!cfg.enabled() || session.surface.normal().y() != 0
                || (previous != null && tick - previous < cfg.cooldownTicks())
                || detector.follow(player, session.surface, settings.attachRange()).isEmpty()) {
            return false;
        }
        Vec3 motion = observed != null && observed.length() <= 1.6 ? observed : session.velocity;
        Vec3 impulse = WallJumpPhysics.directional(motion, session.surface.normal(), cfg,
                config.current().abilities().traversal(), frame, session.running);
        if (impulse.length() == 0 || !detector.canStep(player, impulse)) {
            return false;
        }
        end(id, true, true);
        lastJump.put(id, tick);
        player.setVelocity(new Vector(impulse.x(), impulse.y(), impulse.z()));
        return true;
    }

    @SuppressWarnings("deprecation") // The client-reported ground flag only selects input compensation.
    private static void sendVelocity(WallCrawlSession session, Vec3 velocity, Vec3 normal) {
        var player = session.player;
        var position = player.getLocation();
        var actual = new Vec3(position.getX(), position.getY(), position.getZ());
        var measured = actual.subtract(session.lastPosition);
        session.lastPosition = actual;
        boolean grounded = player.isOnGround();
        Vec3 nominal = vanillaAirStrafe(session.input, normal, position.getYaw(), player.isSprinting())
                .multiply(grounded ? 25 * player.getWalkSpeed() : 1);
        Vec3 command;
        if (session.traversal == null && session.climb == null) {
            command = session.strafe.command(velocity, nominal, measured, grounded);
        } else {
            session.strafe.reset();
            command = velocity.subtract(nominal);
        }
        player.setVelocity(new Vector(command.x(), command.y(), command.z()));
    }

    private static Vec3 intent(WallCrawlSession session) {
        var keys = session.input;
        int forward = (keys.forward() ? 1 : 0) - (keys.backward() ? 1 : 0);
        int right = (keys.right() ? 1 : 0) - (keys.left() ? 1 : 0);
        return session.frame.tangentUp().multiply(forward).add(session.frame.tangentRight().multiply(right));
    }

    private static boolean allowed(WallCrawlSurface surface, WallCrawlConfig settings) {
        return surface.normal().y() == 0 ? settings.surfaces().walls() : settings.surfaces().ceilings();
    }

    private void lose(UUID id) {
        if (end(id, true, false)) {
            unexpected++;
        }
    }

    private void safely(UUID id, Runnable operation) {
        try {
            operation.run();
        } catch (RuntimeException failure) {
            failures++;
            try {
                lose(id);
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            plugin.getLogger().log(Level.WARNING, "Could not update Wall Crawl for " + id, failure);
        }
    }

    private boolean end(UUID id, boolean waitForClear, boolean effect) {
        var session = sessions.remove(id);
        ownership.release(id, Mode.WALL_CRAWL);
        if (session == null) {
            return false;
        }
        if (waitForClear && armed.contains(id)) {
            reattach.put(id, new ReattachLock(session.surface, plugin.getServer().getCurrentTick()));
        }
        try {
            flight.release(id);
        } finally {
            session.close();
        }
        if (effect) {
            emit(session, true);
        }
        return true;
    }

    private void stopAll() {
        armed.clear();
        reattach.clear();
        lastJump.clear();
        for (UUID id : List.copyOf(sessions.keySet())) {
            safely(id, () -> end(id, false, false));
        }
    }

    private void emit(WallCrawlSession session, boolean burst) {
        long start = System.nanoTime();
        try {
            var settings = config.current().abilities();
            int cap = Math.min(settings.wallCrawl().maxParticlesPerPlayer(), settings.webSwing().maxParticlesPerPlayer());
            particles += visuals.surface(session.player, session.surface.anchor(), cap, burst);
        } catch (RuntimeException failure) {
            failures++;
            if (!visualFailureLogged) {
                visualFailureLogged = true;
                plugin.getLogger().log(Level.WARNING, "Could not render a Wall Crawl effect", failure);
            }
        } finally {
            visualNanos += System.nanoTime() - start;
        }
    }

    public void sample(int tick, double paperMillis) {
        if (trace != null) {
            trace.sample(new WallCrawlTrace.Tick(tick, sessions.size(), controllerNanos, physicsNanos, surfaceNanos,
                    transitionNanos, visualNanos, particles, failures, unexpected, transitions, failedTransitions, paperMillis));
        }
        controllerNanos = physicsNanos = surfaceNanos = transitionNanos = visualNanos = 0;
        particles = failures = unexpected = transitions = failedTransitions = 0;
    }

    public String diagnostics() {
        return "Wall Crawl: sessions=" + sessions.size() + " armed=" + armed.size()
                + " tick=" + plugin.getServer().getCurrentTick() + " traversing="
                + sessions.values().stream().filter(session -> session.traversal != null).count();
    }

    private WallCrawlConfig settings() { return config.current().abilities().wallCrawl(); }

    static WallCrawlPhysics.Input input(Input keys) {
        return new WallCrawlPhysics.Input(keys.isForward(), keys.isBackward(), keys.isLeft(), keys.isRight(),
                keys.isSprint(), keys.isSneak());
    }

    static Vec3 vanillaAirStrafe(WallCrawlPhysics.Input input, Vec3 normal, float yaw, boolean sprinting) {
        int forward = (input.forward() ? 1 : 0) - (input.backward() ? 1 : 0);
        int right = (input.right() ? 1 : 0) - (input.left() ? 1 : 0);
        if (forward == 0 && right == 0) {
            return Vec3.ZERO;
        }
        double radians = Math.toRadians(yaw);
        double speed = (sprinting ? .026 : .02) * (input.sneak() ? .3 : 1) / Math.hypot(forward, right);
        Vec3 movement = new Vec3((-Math.sin(radians) * forward - Math.cos(radians) * right) * speed,
                0, (Math.cos(radians) * forward - Math.sin(radians) * right) * speed);
        return movement.subtract(normal.multiply(movement.dot(normal)));
    }

    private record ReattachLock(WallCrawlSurface surface, int tick) {}
}
