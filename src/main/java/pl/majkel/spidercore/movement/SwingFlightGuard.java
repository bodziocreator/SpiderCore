package pl.majkel.spidercore.movement;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.logging.Level;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.persistence.PersistentDataType;

/** Owns temporary vanilla floating exemptions on the server thread. */
public final class SwingFlightGuard implements Listener {
    private static final NamespacedKey RESTORE_CRAWL_FLIGHT = new NamespacedKey("spidercore", "wall_crawl_restore_flight");
    private final Server server;
    private final Predicate<Player> wallCrawl;
    private final Map<UUID, FlightLease> leases = new HashMap<>();

    SwingFlightGuard(Server server) {
        this(server, player -> false);
    }

    public SwingFlightGuard(Server server, Predicate<Player> wallCrawl) {
        this.server = server;
        this.wallCrawl = wallCrawl;
    }

    public void update(Player player, boolean supported) {
        UUID id = player.getUniqueId();
        FlightLease current = leases.get(id);
        if (current != null && current.player() != player) {
            release(id);
            current = null;
        }
        if (!supported || server.getAllowFlight()) {
            release(id);
            return;
        }
        GameMode mode = player.getGameMode();
        if ((mode != GameMode.SURVIVAL && mode != GameMode.ADVENTURE)
                || player.isDead() || !player.isOnline() || player.isFlying()) {
            release(id);
            return;
        }
        boolean previous = player.getAllowFlight();
        if (current == null && !previous) {
            boolean crawlLease = wallCrawl.test(player);
            if (crawlLease) {
                player.getPersistentDataContainer().set(RESTORE_CRAWL_FLIGHT, PersistentDataType.BYTE, (byte) 1);
            }
            // Track ownership before the API updates the client so flight requests are always guarded.
            leases.put(id, new FlightLease(player, previous, crawlLease));
            player.setAllowFlight(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFlightToggle(PlayerToggleFlightEvent event) {
        if (event.isFlying() && (owns(event.getPlayer()) || wallCrawl.test(event.getPlayer()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        // The game mode applies native abilities after this event.
        release(event.getPlayer());
    }

    void release(Player player) {
        if (owns(player)) {
            release(player.getUniqueId());
        }
    }

    public void release(UUID id) {
        FlightLease lease = leases.get(id);
        if (lease != null) {
            lease.player().setAllowFlight(lease.previous());
            if (lease.persisted()) {
                lease.player().getPersistentDataContainer().remove(RESTORE_CRAWL_FLIGHT);
            }
            leases.remove(id);
        }
    }

    public void recoverWallCrawl(Player player) {
        var data = player.getPersistentDataContainer();
        if (data.has(RESTORE_CRAWL_FLIGHT, PersistentDataType.BYTE)) {
            GameMode mode = player.getGameMode();
            if ((mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE) && player.getAllowFlight()) {
                player.setAllowFlight(false);
            }
            data.remove(RESTORE_CRAWL_FLIGHT);
        }
    }

    void close() {
        for (UUID id : List.copyOf(leases.keySet())) {
            try {
                release(id);
            } catch (RuntimeException failure) {
                server.getLogger().log(Level.SEVERE, "Could not restore flight allowance for " + id, failure);
            }
        }
    }

    private boolean owns(Player player) {
        FlightLease lease = leases.get(player.getUniqueId());
        return lease != null && lease.player() == player;
    }

    // Keep the original player object while leased so shutdown can restore it even during disconnection.
    private record FlightLease(Player player, boolean previous, boolean persisted) {
    }
}
