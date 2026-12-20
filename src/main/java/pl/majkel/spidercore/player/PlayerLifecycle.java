package pl.majkel.spidercore.player;

import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.logging.Level;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import pl.majkel.spidercore.config.ConfigManager;
import pl.majkel.spidercore.core.SpiderModule;
import pl.majkel.spidercore.data.DatabaseModule;

public final class PlayerLifecycle implements SpiderModule, Listener {
    private final JavaPlugin plugin;
    private final ConfigManager config;
    private final DatabaseModule database;
    private PlayerStateService state;
    private BukkitTask tickTask;
    private int ticksUntilSave;
    private boolean databaseReady;

    public PlayerLifecycle(JavaPlugin plugin, ConfigManager config, DatabaseModule database) {
        this.plugin = plugin;
        this.config = config;
        this.database = database;
    }

    @Override
    public String id() {
        return "players";
    }

    @Override
    public Set<String> dependencies() {
        return Set.of("configuration", "database");
    }

    @Override
    public void enable() {
        databaseReady = false;
        state = new PlayerStateService(database.repository(), plugin.getLogger());
        ticksUntilSave = config.current().core().autosaveIntervalTicks();
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            join(player);
        }
        tickTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
    }

    public PlayerStateService state() {
        return state;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        join(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        state.quit(event.getPlayer().getUniqueId());
    }

    private void join(Player player) {
        state.join(player.getUniqueId(), config.current().abilities().spiderSenseEnabledByDefault());
    }

    private void tick() {
        if (!databaseReady) {
            var ready = database.initialization();
            if (!ready.isDone()) {
                return;
            }
            try {
                ready.join();
                databaseReady = true;
            } catch (CompletionException failure) {
                plugin.getLogger().log(Level.SEVERE, "Could not initialize SpiderCore database", failure.getCause());
                plugin.getServer().getPluginManager().disablePlugin(plugin);
                return;
            }
        }
        state.applyResults(uuid -> {
            Player player = plugin.getServer().getPlayer(uuid);
            return player != null && player.isOnline();
        });
        if (--ticksUntilSave == 0) {
            state.autosave();
            ticksUntilSave = config.current().core().autosaveIntervalTicks();
        }
    }

    @Override
    public void disable() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        try {
            HandlerList.unregisterAll(this);
        } finally {
            if (state != null) {
                state.stop();
                state = null;
            }
        }
    }
}
