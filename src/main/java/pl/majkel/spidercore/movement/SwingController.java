package pl.majkel.spidercore.movement;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import com.destroystokyo.paper.event.server.ServerTickStartEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntSupplier;
import java.util.logging.Level;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import pl.majkel.spidercore.config.ConfigManager;
import pl.majkel.spidercore.config.Settings;
import pl.majkel.spidercore.core.SpiderModule;
import pl.majkel.spidercore.item.ItemIdentityService;
import pl.majkel.spidercore.movement.MovementModeManager.Mode;
import pl.majkel.spidercore.movement.crawl.WallCrawlService;
import pl.majkel.spidercore.physics.SwingControl;
import pl.majkel.spidercore.physics.PhysicsConfig;
import pl.majkel.spidercore.web.zip.WebZipTarget;
import pl.majkel.spidercore.physics.SwingPhysics;
import pl.majkel.spidercore.physics.SwingPhysicsInput;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebRayTracer;
import pl.majkel.spidercore.web.WebShooterListener;
import pl.majkel.spidercore.web.WebVisualService;
import pl.majkel.spidercore.web.bind.WebBindService;
import pl.majkel.spidercore.web.zip.WebZipService;

public final class SwingController implements SpiderModule, Listener {
    private static final int MAX_COOLDOWN_TICKS = 200;
    private static final int OVERSTRETCH_GRACE_TICKS = 8;
    private static final double PREDICTION_TICKS = 2;
    private static final double PREDICTED_DOWNWARD_TRAVEL = 0.05;
    private static final double MAX_POSITION_SAMPLE = 4;
    private static final double MIN_VELOCITY_CHANGE = 1.0 / 8_000;

    private final JavaPlugin plugin;
    private final ConfigManager config;
    private final WebShooterListener input;
    private final SwingFlightGuard flight;
    private final SwingTickTrace trace;
    private final MovementModeManager ownership;
    private final Map<UUID, Integer> lastLaunch = new HashMap<>();
    private final Map<UUID, Double> launchHeight = new HashMap<>();
    private final WebZipService zip;
    private final WallCrawlService crawl;
    private final SwingSessionManager sessions = new SwingSessionManager();
    private final Map<UUID, Integer> lastShot = new HashMap<>();
    private final WebRayTracer rayTracer;
    private final SwingPhysics physics = new SwingPhysics();
    private final WebVisualService visuals;
    private final SwingMetrics metrics = new SwingMetrics();
    private int visualTick;
    private boolean visualTickSet;
    private int renderOffset;
    private long visualNanos;
    private int particles;
    private int sampledSessions;
    private long sampledControllerNanos;
    private long sampledPhysicsNanos;
    private boolean visualFailureLogged;
    private int failures;
    private int unexpectedEnds;
    private int tracedTick;

    public SwingController(JavaPlugin plugin, ConfigManager config, ItemIdentityService identity, WebBindService bind,
                           WebZipService zip, WallCrawlService crawl, MovementModeManager ownership, WebRayTracer rayTracer,
                           WebVisualService visuals, SwingFlightGuard flight) {
        this.plugin = plugin;
        this.config = config;
        this.input = new WebShooterListener(identity, this, bind, zip, crawl);
        this.zip = zip;
        this.crawl = crawl;
        this.ownership = ownership;
        this.rayTracer = rayTracer;
        this.visuals = visuals;
        this.flight = flight;
        this.trace = SwingTickTrace.configured();
    }

    @Override
    public String id() {
        return "swing";
    }

    @Override
    public Set<String> dependencies() {
        return Set.of("configuration", "web-bind", "web-zip", "wall-crawl");
    }

    @Override
    public void enable() {
        var manager = plugin.getServer().getPluginManager();
        manager.registerEvents(this, plugin);
        manager.registerEvents(input, plugin);
        manager.registerEvents(flight, plugin);
    }

    @Override
    public void disable() {
        flight.close();
        HandlerList.unregisterAll(input);
        HandlerList.unregisterAll(this);
        HandlerList.unregisterAll(flight);
        endAll();
        lastShot.clear();
        lastLaunch.clear();
        launchHeight.clear();
        ownership.input().clear();
        visuals.beginTick(0);
        if (trace != null) {
            trace.write(plugin.getLogger());
        }
    }

    public boolean canShoot(Player player) {
        return settings().enabled() && MovementModeManager.canControl(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInput(org.bukkit.event.player.PlayerInputEvent event) {
        ownership.input().change(event.getPlayer(), event.getInput());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKnockback(io.papermc.paper.event.entity.EntityKnockbackEvent event) {
        if (event.getEntity() instanceof Player p) {
            ownership.input().knockback(p, plugin.getServer().getCurrentTick());
        }
    }

    public void zipIntent(Player player) {
        ownership.input().zipIntent(player);
    }

    public void shoot(Player player) {
        if (!canShoot(player)) {
            return;
        }
        Settings.WebSwing settings = settings();
        int tick = plugin.getServer().getCurrentTick();
        UUID id = player.getUniqueId();
        Integer previous = lastShot.get(id);
        if (previous != null && tick - previous < settings.cooldownTicks()) {
            return;
        }
        lastShot.put(id, tick);
        var hit = rayTracer.trace(player, settings.maxRange());
        if (hit.isEmpty()) {
            return;
        }
        var anchor = hit.get();
        Vec3 position = referencePosition(player);
        var next = new SwingSession(id, anchor, position, settings.physics(), settings.physicsUpdateInterval(), tick);
        if (!Double.isFinite(player.getVelocity().lengthSquared()) || !position.isFinite()) return;
        ownership.input().begin(player);
        ownership.claim(id, Mode.SWINGING, this::end);
        flight.release(player);
        sessions.attach(next);
        emit(() -> visuals.shot(player, anchor, settings.particleSpacing(), settings.maxParticlesPerPlayer()));
    }

    public boolean release(Player player) {
        SwingSession session = sessions.release(player.getUniqueId());
        if (session == null) {
            return false;
        }
        ownership.release(player.getUniqueId(), Mode.SWINGING);
        try {
            flight.release(player);
            Settings.WebSwing settings = settings();
            emit(() -> visuals.release(player, session.anchor, settings.maxParticlesPerPlayer()));
        } finally {
            session.end();
        }
        return true;
    }

    public String diagnostics() {
        return metrics.summary() + (trace == null ? "" : " tick=" + tracedTick) + " | " + zip.diagnostics()
                + " | " + crawl.diagnostics();
    }

    @EventHandler
    public void onTick(ServerTickStartEvent event) {
        int tick = plugin.getServer().getCurrentTick();
        Settings.WebSwing settings = settings();
        // The first tick has no preceding tick-end event to open the visual budget.
        openVisualTick(event.getTickNumber(), settings);
        // Give each mode first access to the shared budget on alternate visual ticks.
        boolean zipFirst = Math.floorDiv(tick, settings.visualUpdateInterval()) % 2 == 0;
        if (zipFirst) {
            zip.tick(tick);
        }
        tickSwing(tick, settings);
        if (!zipFirst) {
            zip.tick(tick);
        }
        crawl.tick(tick);
    }

    private void tickSwing(int tick, Settings.WebSwing settings) {
        if ((tick & 31) == 0) {
            lastShot.values().removeIf(shotTick -> tick - shotTick >= MAX_COOLDOWN_TICKS);
        }
        if (!settings.enabled()) {
            endAll();
        }
        if (sessions.size() == 0) {
            return;
        }

        long start = System.nanoTime();
        long physicsNanos = 0;
        long visualBefore = visualNanos;
        var current = sessions.snapshot();
        boolean render = Math.floorMod(tick, settings.visualUpdateInterval()) == 0;
        int offset = render ? Math.floorMod(renderOffset++, current.size()) : 0;
        for (int index = 0; index < current.size(); index++) {
            var session = current.get((index + offset) % current.size());
            try {
                var player = plugin.getServer().getPlayer(session.playerId);
                if (player == null || !MovementModeManager.canControl(player) || ownership.mode(session.playerId) != Mode.SWINGING
                        || !rayTracer.isValid(player.getWorld(), session.anchor)) {
                    endUnexpectedly(session.playerId);
                    continue;
                }
                physicsNanos += update(player, session, tick, settings.control());
                if (render && session.state() == SwingState.ATTACHED) {
                    emit(() -> visuals.rope(player, session.anchor, settings.particleSpacing(), settings.maxParticlesPerPlayer()));
                }
            } catch (RuntimeException failure) {
                failures++;
                endUnexpectedly(session.playerId);
                plugin.getLogger().log(Level.WARNING, "Could not update swing for " + session.playerId, failure);
            }
        }
        long controller = System.nanoTime() - start - physicsNanos - (visualNanos - visualBefore);
        sampledSessions = sessions.size();
        sampledControllerNanos = Math.max(0, controller);
        sampledPhysicsNanos = physicsNanos;
    }

    private long update(Player player, SwingSession session, int tick, SwingControl.Tuning control) {
        Vec3 position = referencePosition(player);
        Vec3 displacement = position.subtract(session.lastPosition);
        int elapsed = tick - session.lastPositionTick;
        session.lastPosition = position;
        session.lastPositionTick = tick;

        Vec3 fromAnchor = position.subtract(session.anchor.position());
        double distance = fromAnchor.length();
        double extension = distance - session.ropeLength;
        if (!Double.isFinite(extension)) {
            failures++;
            endUnexpectedly(session.playerId);
            return 0;
        }
        if (extension > Math.max(2, session.ropeLength * 0.15)) {
            if (++session.overstretchTicks >= OVERSTRETCH_GRACE_TICKS) {
                endUnexpectedly(session.playerId);
                return 0;
            }
        } else {
            session.overstretchTicks = 0;
        }
        flight.update(player, !plugin.getServer().getAllowFlight()
                && elapsed == 1 && isStationaryHang(fromAnchor, displacement, extension)
                && !player.collidesAt(player.getLocation().subtract(0, 0.125, 0)));
        if (tick - session.lastPhysicsTick < session.physicsInterval) {
            return 0;
        }
        session.lastPhysicsTick = tick;

        Vector nativeVelocity = player.getVelocity();
        Vec3 velocity = new Vec3(nativeVelocity.getX(), nativeVelocity.getY(), nativeVelocity.getZ());
        Vec3 recentCorrection = tick - session.lastCorrectionTick <= 2 ? session.lastCorrection : null;
        Vec3 movement = elapsed == 1 ? estimateMovement(velocity, displacement, recentCorrection) : velocity;
        double downhill = elapsed == 1 && displacement.y() < -0.025 ? PREDICTED_DOWNWARD_TRAVEL : 0;
        long start = System.nanoTime();
        var frame = ownership.input().take(player);
        if (frame.jumpPressed() && launch(player, session, tick, movement, fromAnchor, frame.look(), control)) {
            return System.nanoTime() - start;
        }
        var limits = session.physics;
        double speed = movement.length();
        // Shed inherited excess gradually. Never raise the limit for pumping or an external hit mid-arc.
        if (session.transfer) session.entryLimit = Math.min(3.9, speed);
        session.entryLimit = Math.max(0, Math.min(session.entryLimit, speed) - .12);
        if (session.entryLimit > limits.maxSpeed()) {
            limits = new PhysicsConfig(limits.minRopeLength(), limits.maxRopeLength(),
                    session.entryLimit, limits.constraintTolerance());
        }
        Vec3 desired = SwingControl.steer(movement, fromAnchor, frame.look(), frame.right(),
                frame.forward(), frame.side(), session.transfer, session.ropeLength, session.physics, control);
        if (session.transfer && !desired.equals(movement) && !clear(player, desired)) {
            desired = movement;
        }
        session.transfer = false;
        if (frame.shiftAction() && control.reel() > 0 && extension <= limits.constraintTolerance()) {
            double length = Math.max(limits.minRopeLength(), session.ropeLength - control.reel());
            if (length < session.ropeLength && distance > 1e-6) {
                Vec3 normal = fromAnchor.multiply(1 / distance);
                double radial = desired.dot(normal);
                double target = Math.min(radial, Math.max(-control.reel(), length - distance));
                Vec3 pull = desired.add(normal.multiply(target - radial));
                // Commit only reachable length. No accumulated error when the body cannot move.
                if (pull.length() <= limits.maxSpeed() && clear(player, pull)
                        && clear(player, normal.multiply(-control.reel()))) {
                    double predicted = fromAnchor.add(pull).length();
                    session.ropeLength = Math.min(session.ropeLength, Math.max(length, predicted));
                    desired = pull;
                }
            }
        }
        var result = physics.solvePredictive(new SwingPhysicsInput(session.anchor.position(), position, desired,
                session.ropeLength, limits), PREDICTION_TICKS, downhill);
        long cost = System.nanoTime() - start;
        if (!result.valid()) {
            failures++;
            endUnexpectedly(session.playerId);
        } else if (requiresVelocityWrite(movement, result.velocity(), true)) {
            Vec3 limited = result.velocity();
            player.setVelocity(new Vector(limited.x(), limited.y(), limited.z()));
            session.lastCorrection = limited;
            session.lastCorrectionTick = tick;
        }
        return cost;
    }

    private static boolean clear(Player player, Vec3 step) {
        if (!WebZipTarget.pathChunksLoaded(player, step)) return false;
        int samples = Math.max(1, (int) Math.ceil(step.length() / .2));
        Location probe = player.getLocation();
        Vec3 delta = step.multiply(1d / samples);
        for (int i = 0; i < samples; i++) {
            if (player.collidesAt(probe.add(delta.x(), delta.y(), delta.z()))) return false;
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    private boolean launch(Player player, SwingSession session, int tick, Vec3 motion, Vec3 offset,
                           Vec3 look, SwingControl.Tuning tuning) {
        UUID id = session.playerId;
        Integer last = lastLaunch.get(id);
        Double previousY = launchHeight.get(id);
        double y = player.getLocation().getY();
        double speed = motion.length();
        if (player.isOnGround() || !player.hasGravity() || !Double.isFinite(speed)
                || speed < .15 || (last != null && tick - last < tuning.launchCooldown())
                || (previousY != null && y > previousY - 1)) return false;
        Vec3 next = SwingControl.launch(motion, offset, look, tuning);
        if (!next.isFinite() || !clear(player, next) || !release(player)) return false;
        lastLaunch.put(id, tick);
        launchHeight.put(id, y);
        ownership.input().blockCapture(id, tick);
        player.setVelocity(new Vector(next.x(), next.y(), next.z()));
        return true;
    }

    static boolean isStationaryHang(Vec3 fromAnchor, Vec3 displacement, double extension) {
        return fromAnchor.y() < -0.5 && Math.hypot(fromAnchor.x(), fromAnchor.z()) <= -fromAnchor.y() * 0.25
                && displacement.y() >= -0.08 && displacement.y() <= 0.18
                && Math.hypot(displacement.x(), displacement.z()) < 0.06
                && Math.abs(extension) < 0.3;
    }

    static boolean requiresVelocityWrite(Vec3 input, Vec3 output, boolean changed) {
        return changed && output.subtract(input).length() >= MIN_VELOCITY_CHANGE;
    }

    static Vec3 withObservedMovement(Vec3 velocity, Vec3 displacement) {
        double distance = displacement.length();
        if (!Double.isFinite(distance) || distance > MAX_POSITION_SAMPLE) {
            return velocity;
        }
        // Player input drives horizontal movement on the client; Bukkit's delta can be zero while walking.
        boolean useObservedHorizontal = Math.hypot(velocity.x(), velocity.z()) < MIN_VELOCITY_CHANGE;
        return new Vec3(useObservedHorizontal ? displacement.x() : velocity.x(),
                Math.abs(velocity.y()) < MIN_VELOCITY_CHANGE ? displacement.y() : velocity.y(),
                useObservedHorizontal ? displacement.z() : velocity.z());
    }

    static Vec3 estimateMovement(Vec3 velocity, Vec3 displacement, Vec3 recentCorrection) {
        Vec3 fallback = withObservedMovement(velocity, displacement);
        if (recentCorrection == null) {
            return fallback;
        }
        double observed = Math.hypot(displacement.x(), displacement.z());
        double nativeSpeed = Math.hypot(velocity.x(), velocity.z());
        double alignment = velocity.x() * displacement.x() + velocity.z() * displacement.z();
        double correctionDifference = Math.hypot(velocity.x() - recentCorrection.x(), velocity.z() - recentCorrection.z());
        // Only supersede a nonzero native component if it still resembles our own last correction.
        if (correctionDifference <= Math.max(0.01, 0.12 * nativeSpeed)
                && observed >= 0.025 && displacement.length() <= MAX_POSITION_SAMPLE
                && (observed > 1.35 * nativeSpeed || alignment < 0.5 * observed * nativeSpeed)) {
            return new Vec3(displacement.x(), fallback.y(), displacement.z());
        }
        return fallback;
    }

    private void endUnexpectedly(UUID uuid) {
        end(uuid);
        unexpectedEnds++;
    }

    private void end(UUID uuid) {
        sessions.end(uuid);
        ownership.release(uuid, Mode.SWINGING);
        flight.release(uuid);
    }

    private void end(Player player) {
        ownership.input().forget(player.getUniqueId());
        lastLaunch.remove(player.getUniqueId());
        launchHeight.remove(player.getUniqueId());
        sessions.end(player.getUniqueId());
        UUID id = player.getUniqueId();
        try {
            if (ownership.mode(id) == Mode.SWINGING) {
                ownership.release(id, Mode.SWINGING);
                flight.release(player);
            }
        } finally {
            zip.cancel(id);
            crawl.forget(player);
        }
    }

    private void endAll() {
        for (var session : sessions.snapshot()) {
            try {
                end(session.playerId);
            } catch (RuntimeException failure) {
                plugin.getLogger().log(Level.WARNING, "Could not release swing state for " + session.playerId, failure);
            }
        }
    }

    private static Vec3 referencePosition(Player player) {
        Location feet = player.getLocation();
        return new Vec3(feet.getX(), feet.getY() + 0.9, feet.getZ());
    }

    private Settings.WebSwing settings() {
        return config.current().abilities().webSwing();
    }

    private void openVisualTick(int tick, Settings.WebSwing settings) {
        if (!visualTickSet || visualTick != tick) {
            if (visualTickSet) {
                metrics.sample(sampledSessions, sampledControllerNanos, sampledPhysicsNanos, visualNanos, particles);
            }
            visualTickSet = true;
            visualTick = tick;
            sampledSessions = 0;
            sampledControllerNanos = 0;
            sampledPhysicsNanos = 0;
            failures = 0;
            unexpectedEnds = 0;
            visualNanos = 0;
            particles = 0;
            visuals.openTick(tick, settings.globalVisualBudget());
        }
    }

    private void emit(IntSupplier action) {
        long start = System.nanoTime();
        try {
            particles += action.getAsInt();
        } catch (RuntimeException failure) {
            failures++;
            if (!visualFailureLogged) {
                visualFailureLogged = true;
                plugin.getLogger().log(Level.WARNING, "Could not render a SpiderCore web effect", failure);
            }
        } finally {
            visualNanos += System.nanoTime() - start;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTickEnd(ServerTickEndEvent event) {
        zip.sample(event.getTickNumber(), event.getTickDuration());
        crawl.sample(event.getTickNumber(), event.getTickDuration());
        if (trace != null) {
            tracedTick = event.getTickNumber();
            trace.sample(event.getTickNumber(), sessions.size(), sampledControllerNanos,
                    sampledPhysicsNanos, visualNanos, particles, failures, unexpectedEnds, event.getTickDuration());
        }
        // Paper can handle packets before the next tick-start event. Charge them to the new sample.
        openVisualTick(event.getTickNumber() + 1, settings());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        end(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    @SuppressWarnings("deprecation")
    public void onDeniedMove(PlayerMoveEvent event) {
        if (!event.isCancelled() && !launchHeight.isEmpty() && event.getPlayer().isOnGround()) {
            launchHeight.remove(event.getPlayer().getUniqueId());
        }
        if (event.isCancelled()) {
            zip.cancel(event.getPlayer().getUniqueId());
            crawl.forget(event.getPlayer());
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        end(event.getPlayer());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        end(event.getEntity());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        end(event.getPlayer());
        zip.quit(id);
        lastShot.remove(id);
    }
}
