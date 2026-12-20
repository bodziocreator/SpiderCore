package pl.majkel.spidercore.ability.agility;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import com.destroystokyo.paper.event.server.ServerTickStartEvent;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import pl.majkel.spidercore.core.SpiderModule;
import pl.majkel.spidercore.movement.MovementModeManager;
import pl.majkel.spidercore.movement.MovementModeManager.Mode;

/** Reconciles passive modifiers and adds optional steering in the shared movement tick. */
public final class EnhancedAgilityService implements SpiderModule, Listener {
    private static final int VALIDATION_INTERVAL = 10;

    private final JavaPlugin plugin;
    private final Supplier<AgilityConfig> config;
    private final Predicate<Player> active;
    private final MovementModeManager ownership;
    private final AgilityAttributes attributes;
    private final Map<UUID, TrackedPlayer> tracked = new HashMap<>();
    private final Set<UUID> ownedAtStart = new HashSet<>();
    private final Set<UUID> loggedErrors = new HashSet<>();
    private long reconcileNanos;
    private long airControlNanos;
    private int activeModifiers;
    private int errors;

    public EnhancedAgilityService(JavaPlugin plugin, Supplier<AgilityConfig> config, Predicate<Player> active,
                                  MovementModeManager ownership) {
        this(plugin, config, active, ownership, new AgilityAttributes());
    }

    EnhancedAgilityService(JavaPlugin plugin, Supplier<AgilityConfig> config, Predicate<Player> active,
                           MovementModeManager ownership, AgilityAttributes attributes) {
        this.plugin = plugin;
        this.config = config;
        this.active = active;
        this.ownership = ownership;
        this.attributes = attributes;
    }

    @Override public String id() { return "agility"; }
    @Override public Set<String> dependencies() { return Set.of("configuration", "players"); }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        reconcileAll();
    }

    @Override
    public void disable() {
        HandlerList.unregisterAll(this);
        for (TrackedPlayer entry : List.copyOf(tracked.values())) {
            forget(entry.player);
        }
        tracked.clear();
        ownedAtStart.clear();
        loggedErrors.clear();
        activeModifiers = 0;
    }

    public void reconcileAll() {
        var cfg = config.get();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            reconcile(player, cfg);
        }
    }

    public void reconcile(Player player) {
        reconcile(player, config.get());
    }

    private void reconcile(Player player, AgilityConfig cfg) {
        long start = System.nanoTime();
        try {
            if (!cfg.enabled() || !player.isOnline() || player.isDead() || !active.test(player)) {
                forget(player);
                return;
            }
            UUID id = player.getUniqueId();
            TrackedPlayer entry = tracked.get(id);
            if (entry == null || entry.player != player) {
                if (entry != null) {
                    forget(entry.player);
                }
                entry = new TrackedPlayer(player);
                tracked.put(id, entry);
            }
            reconcileAttributes(entry, cfg, canSteer(player));
        } catch (RuntimeException failure) {
            reportFailure(player, failure);
            forget(player);
        } finally {
            reconcileNanos += System.nanoTime() - start;
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void rememberMovementOwnership(ServerTickStartEvent event) {
        long start = System.nanoTime();
        ownedAtStart.clear();
        var cfg = config.get();
        for (TrackedPlayer entry : tracked.values()) {
            UUID id = entry.player.getUniqueId();
            if (ownership.mode(id) != Mode.IDLE) {
                ownedAtStart.add(id);
                // Remove the attributes before the existing controller updates this player.
                updateAttributes(entry, cfg, false);
            }
        }
        reconcileNanos += System.nanoTime() - start;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void updateMovement(ServerTickStartEvent event) {
        long start = System.nanoTime();
        long reconciledBefore = reconcileNanos;
        long steeredBefore = airControlNanos;
        if (event.getTickNumber() % VALIDATION_INTERVAL == 0) {
            reconcileAll();
        }
        var cfg = config.get();
        for (TrackedPlayer entry : tracked.values()) {
            Player player = entry.player;
            boolean available = cfg.enabled() && canSteer(player) && active.test(player);
            updateAttributes(entry, cfg, available);
            if (available && (cfg.airControlEnabled() || cfg.diveAcceleration() > 0)) {
                long airStart = System.nanoTime();
                try {
                    AirControl.update(player, cfg, ownership, ownedAtStart.contains(player.getUniqueId()));
                } catch (RuntimeException failure) {
                    reportFailure(player, failure);
                } finally {
                    airControlNanos += System.nanoTime() - airStart;
                }
            }
        }
        reconcileNanos += System.nanoTime() - start - (reconcileNanos - reconciledBefore)
                - (airControlNanos - steeredBefore);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        reconcile(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        forget(event.getPlayer());
        loggedErrors.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        forget(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerPostRespawnEvent event) {
        reconcile(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        if (!normalMode(event.getNewGameMode())) {
            forget(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFallDamage(EntityDamageEvent event) {
        if (event.isCancelled() || event.getCause() != EntityDamageEvent.DamageCause.FALL
                || !(event.getEntity() instanceof Player player)) {
            return;
        }
        long start = System.nanoTime();
        var cfg = config.get();
        if (cfg.enabled() && cfg.fallDamageReduction() > 0 && active.test(player)) {
            event.setDamage(event.getDamage() * (1 - cfg.fallDamageReduction()));
        }
        reconcileNanos += System.nanoTime() - start;
    }

    public TickMetrics drainMetrics() {
        var sample = new TickMetrics(reconcileNanos, airControlNanos, activeModifiers, errors);
        reconcileNanos = airControlNanos = 0;
        errors = 0;
        return sample;
    }

    private boolean canSteer(Player player) {
        return !ownedAtStart.contains(player.getUniqueId()) && ownership.mode(player.getUniqueId()) == Mode.IDLE
                && normalMode(player.getGameMode()) && player.isOnline() && !player.isDead()
                && !player.isInsideVehicle() && !player.isFlying() && !player.isGliding() && !player.isRiptiding()
                && !player.isSwimming() && !player.isInWater() && !player.isInLava();
    }

    private static boolean normalMode(GameMode mode) {
        return mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE;
    }

    private void updateAttributes(TrackedPlayer entry, AgilityConfig cfg, boolean allowed) {
        if (entry.allowed == allowed) {
            return;
        }
        try {
            reconcileAttributes(entry, cfg, allowed);
        } catch (RuntimeException failure) {
            reportFailure(entry.player, failure);
            removeAttributes(entry.player);
            activeModifiers -= entry.modifiers;
            entry.modifiers = 0;
            entry.allowed = false;
        }
    }

    private void reconcileAttributes(TrackedPlayer entry, AgilityConfig cfg, boolean allowed) {
        int count = attributes.reconcile(entry.player, cfg, allowed);
        activeModifiers += count - entry.modifiers;
        entry.modifiers = count;
        entry.allowed = allowed;
    }

    private void forget(Player player) {
        UUID id = player.getUniqueId();
        TrackedPlayer previous = tracked.get(id);
        if (previous != null && previous.player == player) {
            tracked.remove(id);
            activeModifiers -= previous.modifiers;
            ownedAtStart.remove(id);
        }
        removeAttributes(player);
    }

    private void removeAttributes(Player player) {
        try {
            attributes.remove(player);
        } catch (RuntimeException failure) {
            reportFailure(player, failure);
        }
    }

    private void reportFailure(Player player, RuntimeException failure) {
        errors++;
        if (loggedErrors.add(player.getUniqueId())) {
            plugin.getLogger().log(Level.WARNING, "Could not update SpiderCore Agility for " + player.getName(), failure);
        }
    }

    public record TickMetrics(long reconcileNanos, long airControlNanos, int activeModifiers, int errors) {}

    private static final class TrackedPlayer {
        final Player player;
        int modifiers;
        boolean allowed;

        TrackedPlayer(Player player) {
            this.player = player;
        }
    }
}
