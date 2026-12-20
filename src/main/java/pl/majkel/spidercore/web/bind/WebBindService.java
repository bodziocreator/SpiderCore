package pl.majkel.spidercore.web.bind;

import com.destroystokyo.paper.event.server.ServerTickStartEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntSupplier;
import java.util.logging.Level;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.plugin.java.JavaPlugin;
import pl.majkel.spidercore.config.ConfigManager;
import pl.majkel.spidercore.core.SpiderModule;

public final class WebBindService implements SpiderModule, Listener {
    private static final int VISUAL_INTERVAL = 3;
    private static final int VISUAL_BUDGET = 256;
    private static final int MAX_COOLDOWN = 1200;

    private final JavaPlugin plugin;
    private final ConfigManager config;
    private final WebBindSessionManager sessions;
    private final WebBindRayTracer tracer = new WebBindRayTracer();
    private final WebBindVisualService visuals = new WebBindVisualService();
    private final Map<UUID, Integer> lastHit = new HashMap<>();
    private final boolean profile = Boolean.getBoolean("spidercore.bind.metrics");
    private int visualTick;
    private boolean visualTickSet;
    private int renderOffset;
    private long activeTicks;
    private long updateNanos;
    private long particleCount;
    private int peakTargets;
    private boolean visualFailureLogged;

    public WebBindService(JavaPlugin plugin, ConfigManager config) {
        this.plugin = plugin;
        this.config = config;
        sessions = new WebBindSessionManager(plugin.getLogger());
    }

    @Override public String id() { return "web-bind"; }
    @Override public Set<String> dependencies() { return Set.of("configuration"); }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        for (var world : plugin.getServer().getWorlds()) {
            world.getLivingEntities().forEach(this::recover);
        }
    }

    @Override
    public void disable() {
        HandlerList.unregisterAll(this);
        sessions.endAll();
        lastHit.clear();
        if (profile) {
            long meanNanos = activeTicks == 0 ? 0 : updateNanos / activeTicks;
            plugin.getLogger().info("Web Bind telemetry activeTicks=" + activeTicks + " peakTargets=" + peakTargets
                    + " meanUpdateNanos=" + meanNanos + " particles=" + particleCount);
        }
    }

    /** A recognized target consumes the shot even when its bind is on cooldown or admission is denied. */
    public boolean tryShoot(Player owner) {
        WebBindConfig settings = settings();
        if (!settings.enabled() || !owner.isOnline() || owner.isDead() || owner.getGameMode() == GameMode.SPECTATOR
                || !owner.hasPermission("spidercore.use")) {
            return false;
        }
        var hit = tracer.trace(owner, settings);
        if (hit.isEmpty()) {
            return false;
        }
        var target = hit.get().target();
        if (!target.isValid() || target.isDead() || !target.getWorld().equals(owner.getWorld())) {
            return true;
        }
        int tick = plugin.getServer().getCurrentTick();
        UUID ownerId = owner.getUniqueId();
        Integer previous = lastHit.get(ownerId);
        if (previous != null && tick - previous < settings.cooldownTicks()) {
            return true;
        }
        WebPinAnchor pin = tracer.pin(owner, target, settings).orElse(null);
        if (sessions.tryBind(owner, target, tick, settings, pin)) {
            lastHit.put(ownerId, tick);
            effect(() -> visuals.shot(owner, target, hit.get().point()));
        }
        return true;
    }

    @EventHandler
    public void onTick(ServerTickStartEvent event) {
        if ((event.getTickNumber() & 31) == 0) {
            int currentTick = plugin.getServer().getCurrentTick();
            lastHit.values().removeIf(tick -> currentTick - tick >= MAX_COOLDOWN);
        }
        if (sessions.isEmpty()) {
            return;
        }
        var current = sessions.snapshot();
        long start = profile ? System.nanoTime() : 0;
        WebBindConfig settings = settings();
        if (!settings.enabled()) {
            sessions.endAll();
            return;
        }
        int tick = plugin.getServer().getCurrentTick();
        boolean render = Math.floorMod(event.getTickNumber(), VISUAL_INTERVAL) == 0;
        int offset = render ? Math.floorMod(renderOffset, current.size()) : 0;
        for (int index = 0; index < current.size(); index++) {
            int position = (index + offset) % current.size();
            var session = current.get(position);
            var target = session.target();
            if (!target.isValid() || target.isDead() || !target.getWorld().getUID().equals(session.worldId())
                    || !session.stillRestrained()
                    || (target instanceof Player && (!settings.allowPlayers() || !target.getWorld().getPVP()))) {
                sessions.end(session.targetId());
            } else if (session.expired(tick)) {
                sessions.end(session.targetId());
                effect(() -> visuals.release(target));
            } else if (render) {
                effect(() -> {
                    if (!visuals.canRender()) {
                        return 0;
                    }
                    renderOffset = (position + 1) % current.size();
                    return visuals.render(target, settings.surfacePinEnabled() && session.pin() != null
                            && tracer.isValid(target.getWorld(), session.pin()) ? session.pin() : null);
                });
            }
        }
        if (profile) {
            activeTicks++;
            peakTargets = Math.max(peakTargets, current.size());
            updateNanos += System.nanoTime() - start;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent event) {
        UUID id = event.getEntity().getUniqueId();
        sessions.end(id);
        if (event.getEntity() instanceof Player) {
            sessions.endOwned(id);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRemove(EntityRemoveEvent event) {
        sessions.end(event.getEntity().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLoad(EntitiesLoadEvent event) {
        for (var entity : event.getEntities()) {
            if (entity instanceof LivingEntity living && !sessions.contains(living.getUniqueId())) {
                recover(living);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onUnload(EntitiesUnloadEvent event) {
        for (var entity : event.getEntities()) {
            sessions.end(entity.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        endPlayer(id);
        lastHit.remove(id);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        endPlayer(event.getPlayer().getUniqueId());
    }

    private void endPlayer(UUID id) {
        sessions.end(id);
        for (var session : sessions.endOwned(id)) {
            if (session.target().isValid()) {
                effect(() -> visuals.release(session.target()));
            }
        }
    }

    private WebBindConfig settings() {
        return config.current().abilities().webBind();
    }

    private void recover(LivingEntity target) {
        try {
            WebBindSession.recover(target);
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not recover a persisted SpiderCore bind for "
                    + target.getUniqueId(), failure);
        }
    }

    private void effect(IntSupplier draw) {
        try {
            int tick = plugin.getServer().getCurrentTick();
            if (!visualTickSet || visualTick != tick) {
                visualTickSet = true;
                visualTick = tick;
                visuals.beginTick(VISUAL_BUDGET);
            }
            int emitted = draw.getAsInt();
            if (profile) {
                particleCount += emitted;
            }
        } catch (RuntimeException failure) {
            if (!visualFailureLogged) {
                visualFailureLogged = true;
                plugin.getLogger().log(Level.WARNING, "Could not render a SpiderCore bind effect", failure);
            }
        }
    }
}
