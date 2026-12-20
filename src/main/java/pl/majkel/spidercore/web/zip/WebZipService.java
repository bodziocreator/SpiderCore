package pl.majkel.spidercore.web.zip;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import pl.majkel.spidercore.config.ConfigManager;
import pl.majkel.spidercore.core.SpiderModule;
import pl.majkel.spidercore.movement.MovementModeManager;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebAnchor;
import pl.majkel.spidercore.web.WebRayTracer;
import pl.majkel.spidercore.web.WebVisualService;

public final class WebZipService implements SpiderModule {
    private static final int MAX_COOLDOWN = 1200;

    private final JavaPlugin plugin;
    private final ConfigManager config;
    private final WebRayTracer tracer;
    private final WebZipController controller;
    private final Map<UUID, Integer> lastShot = new HashMap<>();
    private final Set<UUID> authorizing = new HashSet<>();
    private boolean running;

    public WebZipService(JavaPlugin plugin, ConfigManager config, MovementModeManager ownership, WebRayTracer tracer,
                         WebVisualService visuals) {
        this.plugin = plugin;
        this.config = config;
        this.tracer = tracer;
        controller = new WebZipController(plugin.getServer(), plugin.getLogger(), ownership, tracer, visuals);
    }

    @Override public String id() { return "web-zip"; }
    @Override public Set<String> dependencies() { return Set.of("configuration"); }
    @Override public void enable() { running = true; }

    @Override
    public void disable() {
        running = false;
        controller.close();
        lastShot.clear();
        authorizing.clear();
    }

    public boolean tryShoot(Player player) {
        var settings = config.current().abilities();
        var zip = settings.webZip();
        if (!running || authorizing.contains(player.getUniqueId()) || !zip.enabled() || !MovementModeManager.canControl(player)) {
            return false;
        }
        UUID id = player.getUniqueId();
        int tick = plugin.getServer().getCurrentTick();
        Integer previous = lastShot.get(id);
        if (previous != null && tick - previous < zip.cooldownTicks()) {
            return false;
        }
        var candidate = WebZipTarget.find(player, tracer, zip);
        if (candidate.isEmpty()) {
            return false;
        }
        var target = candidate.get();
        var eyes = player.getEyeLocation();
        var event = new WebZipStartEvent(player, target);
        if (!authorizing.add(id)) {
            return false;
        }
        try {
            plugin.getServer().getPluginManager().callEvent(event);
        } finally {
            authorizing.remove(id);
        }
        if (!running || event.isCancelled() || settings != config.current().abilities()
                || !MovementModeManager.canControl(player) || !eyes.equals(player.getEyeLocation())
                || !target.isValid(player, tracer) || !canBrake(player, target, zip)) {
            return false;
        }
        controller.start(player, target, zip, settings.webSwing(), tick);
        lastShot.put(id, tick);
        return true;
    }

    private static boolean canBrake(Player player, WebZipTarget target, WebZipConfig zip) {
        var velocity = player.getVelocity();
        var feet = player.getLocation();
        return canBrake(new Vec3(feet.getX(), feet.getY(), feet.getZ()),
                new Vec3(velocity.getX(), velocity.getY(), velocity.getZ()), target, zip);
    }

    static boolean canBrake(Vec3 feet, Vec3 velocity, WebZipTarget target, WebZipConfig zip) {
        if (!feet.isFinite() || !velocity.isFinite()) {
            return false;
        }
        Vec3 normal = target.normal();
        double incoming = -velocity.dot(normal);
        if (incoming <= zip.arrivalSpeed()) {
            return true;
        }
        double braking = normal.y() > 0 ? Math.max(0.25 * zip.maxDeceleration(), zip.maxDeceleration() - 0.08)
                : zip.maxDeceleration();
        double stoppingDistance = incoming * (0.5 + incoming / (2 * braking));
        return stoppingDistance <= feet.subtract(target.destination()).dot(normal);
    }

    public boolean release(Player player) {
        return controller.release(player, config.current().abilities().webSwing());
    }

    public void cancel(UUID player) { controller.cancel(player); }

    public void quit(UUID player) {
        cancel(player);
        lastShot.remove(player);
    }

    public void tick(int tick) {
        var settings = config.current().abilities();
        if ((tick & 31) == 0) {
            lastShot.values().removeIf(shotTick -> tick - shotTick >= MAX_COOLDOWN);
        }
        controller.tick(tick, settings.webZip().enabled(), settings.webSwing(), settings.traversal());
    }

    public void sample(int tick, double paperMillis) { controller.sample(tick, paperMillis); }
    public void onRun(java.util.function.BiPredicate<Player, WebAnchor> run) { controller.onRun(run); }
    public void onArrival(BiConsumer<Player, WebAnchor> listener) { controller.onArrival(listener); }
    public String diagnostics() {
        return "Web Zip: sessions=" + controller.size() + " tick=" + plugin.getServer().getCurrentTick();
    }
}
