package pl.majkel.spidercore;

import java.nio.file.Path;
import java.util.logging.Level;
import org.bukkit.plugin.java.JavaPlugin;
import pl.majkel.spidercore.ability.agility.EnhancedAgilityService;
import pl.majkel.spidercore.ability.powers.SpiderPowersService;
import pl.majkel.spidercore.ability.powers.SuperhumanTimings;
import pl.majkel.spidercore.ability.strength.SuperhumanStrengthService;
import pl.majkel.spidercore.command.CommandModule;
import pl.majkel.spidercore.config.ConfigManager;
import pl.majkel.spidercore.core.ModuleRegistry;
import pl.majkel.spidercore.data.DatabaseModule;
import pl.majkel.spidercore.item.ItemIdentityService;
import pl.majkel.spidercore.item.WebShooterFactory;
import pl.majkel.spidercore.movement.SwingController;
import pl.majkel.spidercore.movement.SwingFlightGuard;
import pl.majkel.spidercore.movement.MovementModeManager;
import pl.majkel.spidercore.movement.crawl.WallCrawlService;
import pl.majkel.spidercore.player.PlayerLifecycle;
import pl.majkel.spidercore.web.bind.WebBindService;
import pl.majkel.spidercore.web.WebRayTracer;
import pl.majkel.spidercore.web.WebVisualService;
import pl.majkel.spidercore.web.zip.WebZipService;

public final class SpiderCorePlugin extends JavaPlugin {
    private ModuleRegistry modules;

    @Override
    public void onEnable() {
        try {
            var folder = getDataFolder().toPath();
            var config = new ConfigManager(folder);
            var database = new DatabaseModule(folder.resolve("profiles.sqlite"), config);
            var players = new PlayerLifecycle(this, config, database);
            var itemIdentity = new ItemIdentityService();
            var shooters = new WebShooterFactory(config, itemIdentity);
            var bind = new WebBindService(this, config);
            var ownership = new MovementModeManager();
            var powers = new SpiderPowersService(players::state, config);
            var strength = new SuperhumanStrengthService(this, () -> config.current().abilities().superhuman().strength(),
                    () -> config.current().abilities().superhuman().pvpEnabled(), player -> powers.active(player).strength());
            var agility = new EnhancedAgilityService(this, () -> config.current().abilities().superhuman().agility(),
                    player -> powers.active(player).agility(), ownership);
            var rayTracer = new WebRayTracer();
            var visuals = new WebVisualService();
            var zip = new WebZipService(this, config, ownership, rayTracer, visuals);
            var flight = new SwingFlightGuard(getServer(), player ->
                    ownership.mode(player.getUniqueId()) == MovementModeManager.Mode.WALL_CRAWL);
            var crawl = new WallCrawlService(this, config, ownership, rayTracer, visuals, flight);
            zip.onArrival(crawl::zipArrived);
            zip.onRun(crawl::zipRun);
            var swing = new SwingController(this, config, itemIdentity, bind, zip, crawl, ownership, rayTracer, visuals, flight);

            modules = new ModuleRegistry();
            modules.register(config);
            modules.register(database);
            modules.register(players);
            modules.register(bind);
            modules.register(zip);
            modules.register(crawl);
            modules.register(swing);
            modules.register(strength);
            modules.register(agility);
            String metrics = System.getProperty("spidercore.superhuman.metrics");
            if (metrics != null && !metrics.isBlank()) {
                modules.register(new SuperhumanTimings(this, agility, strength, Path.of(metrics)));
            }
            modules.register(new CommandModule(this, config, players, shooters, swing, crawl, powers, agility));
            modules.enable();
            getLogger().info("SpiderCore core enabled.");
        } catch (Exception | LinkageError failure) {
            getLogger().log(Level.SEVERE, "SpiderCore failed to start", failure);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        if (modules == null) {
            return;
        }
        try {
            modules.disable();
            getLogger().info("SpiderCore core disabled.");
        } catch (IllegalStateException failure) {
            getLogger().log(Level.SEVERE, "SpiderCore shutdown failed", failure);
        } finally {
            modules = null;
        }
    }
}
