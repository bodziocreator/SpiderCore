package pl.majkel.spidercore.command;

import java.util.Objects;
import java.util.Set;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import pl.majkel.spidercore.ability.agility.EnhancedAgilityService;
import pl.majkel.spidercore.ability.powers.SpiderPowersService;
import pl.majkel.spidercore.config.ConfigManager;
import pl.majkel.spidercore.core.SpiderModule;
import pl.majkel.spidercore.item.WebShooterFactory;
import pl.majkel.spidercore.movement.SwingController;
import pl.majkel.spidercore.movement.crawl.WallCrawlService;
import pl.majkel.spidercore.player.PlayerLifecycle;

public final class CommandModule implements SpiderModule {
    private final JavaPlugin plugin;
    private final ConfigManager config;
    private final PlayerLifecycle players;
    private final WebShooterFactory shooters;
    private final SwingController swing;
    private final WallCrawlService crawl;
    private final SpiderPowersService powers;
    private final EnhancedAgilityService agility;
    private PluginCommand command;

    public CommandModule(JavaPlugin plugin, ConfigManager config, PlayerLifecycle players,
                         WebShooterFactory shooters, SwingController swing, WallCrawlService crawl,
                         SpiderPowersService powers, EnhancedAgilityService agility) {
        this.plugin = plugin;
        this.config = config;
        this.players = players;
        this.shooters = shooters;
        this.swing = swing;
        this.crawl = crawl;
        this.powers = powers;
        this.agility = agility;
    }

    @Override
    public String id() {
        return "commands";
    }

    @Override
    public Set<String> dependencies() {
        return Set.of("configuration", "players", "swing", "agility");
    }

    @Override
    public void enable() {
        command = Objects.requireNonNull(plugin.getCommand("spider"), "Missing /spider in plugin.yml");
        var executor = new SpiderCommand(plugin.getServer(), config, players.state(), shooters, swing::diagnostics,
                crawl, powers, agility);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    @Override
    public void disable() {
        if (command != null) {
            command.setTabCompleter(null);
            command.setExecutor(null);
            command = null;
        }
    }
}
