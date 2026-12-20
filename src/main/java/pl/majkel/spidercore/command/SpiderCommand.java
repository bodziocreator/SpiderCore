package pl.majkel.spidercore.command;

import java.io.IOException;
import java.math.BigInteger;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import pl.majkel.spidercore.ability.agility.EnhancedAgilityService;
import pl.majkel.spidercore.ability.powers.SpiderPowersService;
import pl.majkel.spidercore.config.ConfigManager;
import pl.majkel.spidercore.item.WebShooterFactory;
import pl.majkel.spidercore.movement.crawl.WallCrawlService;
import pl.majkel.spidercore.player.PlayerStateService;

public final class SpiderCommand implements TabExecutor {
    private static final String USE = "spidercore.use";
    private static final String GIVE = "spidercore.give";
    private static final String ADMIN = "spidercore.admin";
    private static final Map<String, String> PERMISSIONS = Map.of(
            "give", GIVE, "reload", ADMIN, "stats", USE, "debug", "spidercore.debug", "crawl", USE, "powers", USE);
    private static final List<String> POWER_CHOICES = List.of("on", "off", "strength", "agility");

    private final Server server;
    private final ConfigManager config;
    private final PlayerStateService players;
    private final WebShooterFactory shooters;
    private final Supplier<String> swingDiagnostics;
    private final WallCrawlService crawl;
    private final SpiderPowersService powers;
    private final EnhancedAgilityService agility;

    public SpiderCommand(Server server, ConfigManager config, PlayerStateService players,
                         WebShooterFactory shooters, Supplier<String> swingDiagnostics, WallCrawlService crawl,
                         SpiderPowersService powers, EnhancedAgilityService agility) {
        this.server = server;
        this.config = config;
        this.players = players;
        this.shooters = shooters;
        this.swingDiagnostics = swingDiagnostics;
        this.crawl = crawl;
        this.powers = powers;
        this.agility = agility;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            send(sender, PERMISSIONS.values().stream().anyMatch(sender::hasPermission) ? "help" : "no-permission");
            return true;
        }

        String verb = args[0].toLowerCase(Locale.ROOT);
        String permission = PERMISSIONS.get(verb);
        if (permission == null) {
            send(sender, "unknown-command");
        } else if (!sender.hasPermission(permission)) {
            send(sender, "no-permission");
        } else {
            switch (verb) {
                case "give" -> give(sender, args);
                case "reload" -> reload(sender, args);
                case "stats" -> stats(sender, args);
                case "crawl" -> crawl(sender, args);
                case "powers" -> powers(sender, args);
                case "debug" -> {
                    if (args.length == 1) {
                        send(sender, "debug-stats", Map.of("summary", swingDiagnostics.get()));
                    } else {
                        send(sender, "usage-debug");
                    }
                }
                default -> throw new IllegalStateException("Unhandled SpiderCore command: " + verb);
            }
        }
        return true;
    }

    private void powers(CommandSender sender, String[] args) {
        String argument = args.length == 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (args.length > 2 || (args.length == 2 && !POWER_CHOICES.contains(argument))) {
            send(sender, "usage-powers");
            return;
        }
        if (!(sender instanceof Player player)) {
            send(sender, "player-only");
            return;
        }
        switch (players.status(player.getUniqueId())) {
            case LOADING -> send(sender, "profile-loading");
            case ABSENT, FAILED -> send(sender, "profile-unavailable");
            case READY -> {
                if (!argument.isEmpty()) {
                    powers.change(player, SpiderPowersService.Choice.valueOf(argument.toUpperCase(Locale.ROOT)));
                    agility.reconcile(player);
                }
                var active = powers.active(player);
                send(sender, "powers-status", Map.of("powers", powerLabel(active.powers()),
                        "strength", powerLabel(active.strength()), "agility", powerLabel(active.agility())));
            }
        }
    }

    private String powerLabel(boolean enabled) {
        return config.current().messages().render(enabled ? "powers-on" : "powers-off", Map.of());
    }

    private void crawl(CommandSender sender, String[] args) {
        if (args.length != 1) {
            send(sender, "usage-crawl");
        } else if (sender instanceof Player player) {
            send(player, switch (crawl.toggle(player)) {
                case ENABLED -> "crawl-armed";
                case DISABLED -> "crawl-disabled";
                case UNAVAILABLE -> "crawl-unavailable";
            });
        } else {
            send(sender, "player-only");
        }
    }

    private void give(CommandSender sender, String[] args) {
        if (args.length != 2) {
            send(sender, "usage-give");
            return;
        }
        Player target = server.getPlayerExact(args[1]);
        if (target == null || !target.isOnline()) {
            send(sender, "player-not-found", Map.of("player", args[1]));
            return;
        }
        var variables = Map.of("player", target.getName());
        if (!target.getInventory().addItem(shooters.createWebShooter()).isEmpty()) {
            send(sender, "inventory-full", variables);
            return;
        }
        send(sender, "give-success", variables);
        if (!sender.equals(target)) {
            send(target, "item-received");
        }
    }

    private void reload(CommandSender sender, String[] args) {
        if (args.length != 1) {
            send(sender, "usage-reload");
            return;
        }
        try {
            config.reload();
            agility.reconcileAll();
            send(sender, "reload-success");
        } catch (IOException | IllegalArgumentException | IllegalStateException failure) {
            server.getLogger().log(Level.WARNING, () -> "Could not reload SpiderCore configuration: " + failure.getMessage());
            send(sender, "reload-failed");
        }
    }

    private void stats(CommandSender sender, String[] args) {
        if (args.length != 1) {
            send(sender, "usage-stats");
            return;
        }
        if (!(sender instanceof Player player)) {
            send(sender, "player-only");
            return;
        }
        var uuid = player.getUniqueId();
        switch (players.status(uuid)) {
            case LOADING -> send(sender, "profile-loading");
            case ABSENT, FAILED -> send(sender, "profile-unavailable");
            case READY -> {
                var profile = players.profile(uuid);
                BigInteger total = profile.usageStats().values().stream()
                        .map(BigInteger::valueOf)
                        .reduce(BigInteger.ZERO, BigInteger::add);
                send(sender, "stats", Map.of(
                        "unlocked", Integer.toString(profile.unlockedAbilities().size()),
                        "uses", total.toString(),
                        "sense", profile.spiderSenseEnabled() ? "ON" : "OFF"));
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return PERMISSIONS.keySet().stream()
                    .filter(verb -> sender.hasPermission(PERMISSIONS.get(verb)))
                    .filter(verb -> matches(verb, args[0]))
                    .sorted()
                    .toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("give") && sender.hasPermission(GIVE)) {
            return server.getOnlinePlayers().stream()
                    .filter(target -> !(sender instanceof Player player) || player.canSee(target))
                    .map(Player::getName)
                    .filter(name -> matches(name, args[1]))
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("powers") && sender instanceof Player
                && sender.hasPermission(USE)) {
            return POWER_CHOICES.stream().filter(choice -> matches(choice, args[1])).toList();
        }
        return List.of();
    }

    private static boolean matches(String text, String prefix) {
        return text.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    private void send(CommandSender sender, String key) {
        send(sender, key, Map.of());
    }

    private void send(CommandSender sender, String key, Map<String, String> variables) {
        sender.sendMessage(Component.text(config.current().messages().render(key, variables)));
    }
}
