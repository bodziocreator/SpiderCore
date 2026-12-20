package pl.majkel.spidercore.config;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import pl.majkel.spidercore.ability.agility.AgilityConfig;
import pl.majkel.spidercore.ability.strength.StrengthConfig;
import pl.majkel.spidercore.core.SpiderModule;
import pl.majkel.spidercore.physics.PhysicsConfig;
import pl.majkel.spidercore.movement.crawl.WallCrawlConfig;
import pl.majkel.spidercore.web.bind.WebBindConfig;
import pl.majkel.spidercore.web.zip.WebZipConfig;

public final class ConfigManager implements SpiderModule {
    private static final String BUSY_TIMEOUT = "database.busy-timeout-ms";
    private static final String AUTOSAVE_INTERVAL = "profiles.autosave-interval-ticks";
    private static final Map<String, Set<String>> MESSAGE_PLACEHOLDERS = Map.of(
            "give-success", Set.of("player"),
            "player-not-found", Set.of("player"),
            "inventory-full", Set.of("player"),
            "stats", Set.of("unlocked", "uses", "sense"),
            "debug-stats", Set.of("summary"),
            "powers-status", Set.of("powers", "strength", "agility"));

    private final Path folder;
    private volatile Settings current;

    public ConfigManager(Path folder) {
        this.folder = folder;
    }

    @Override
    public String id() {
        return "configuration";
    }

    @Override
    public void enable() throws IOException {
        reload();
    }

    @Override
    public void disable() {
        current = null;
    }

    public Settings current() {
        Settings snapshot = current;
        if (snapshot == null) {
            throw new IllegalStateException("SpiderCore configuration is not loaded");
        }
        return snapshot;
    }

    public void reload() throws IOException {
        Files.createDirectories(folder);
        YamlFile config = read("config.yml");
        YamlFile abilities = read("abilities.yml");
        int version = abilities.values().contains("dynamic-version")
                ? abilities.integer("dynamic-version", 1, 2) : 0;
        boolean migrate = current == null && version < 2;
        if (migrate) {
            if (version == 0) migrateDynamic(abilities);
            migrateTraversal(abilities);
        }
        YamlFile messages = read("messages.yml");

        var coreSettings = new Settings.Core(
                config.integer(BUSY_TIMEOUT, 100, 30_000),
                config.integer(AUTOSAVE_INTERVAL, 20, 72_000));
        var abilitySettings = new Settings.Abilities(
                abilities.bool("spider-sense.enabled-by-default"), webSwing(abilities), webBind(abilities),
                webZip(abilities), wallCrawl(abilities), superhuman(abilities), traversal(abilities));
        var templates = new HashMap<String, String>();
        for (String key : messages.defaults().getKeys(false)) {
            Set<String> expected = MESSAGE_PLACEHOLDERS.getOrDefault(key, Set.of());
            String template = messages.text(key);
            if (!Settings.Messages.hasPlaceholders(template, expected)) {
                throw messages.invalid(key, expected.isEmpty()
                        ? "must not contain placeholders"
                        : "must contain exactly these placeholders " + expected);
            }
            templates.put(key, template);
        }

        checkReloadable(config, coreSettings);
        if (migrate) {
            Path original = folder.resolve("abilities.yml");
            Path temp = Files.createTempFile(folder, "abilities-", ".tmp");
            try {
                Files.writeString(temp, abilities.values().saveToString(), StandardCharsets.UTF_8);
                Path backup = folder.resolve("abilities.yml.pre-dynamic-" + System.currentTimeMillis() + ".bak");
                Files.copy(original, backup);
                Files.move(temp, original, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
        }
        current = new Settings(coreSettings, abilitySettings, new Settings.Messages(templates));
    }

    private static void migrateTraversal(YamlFile file) throws IOException {
        String z = "web-zip.", w = "wall-crawl.", m = w + "movement.", j = w + "wall-jump.";
        var old = new HashMap<String, Number>();
        old.put(z + "max-range", 32);
        old.put(z + "max-speed", 1.35);
        old.put(z + "max-acceleration", .16);
        old.put(z + "max-deceleration", .18);
        old.put(z + "cooldown-ticks", 15);
        old.put(m + "normal-speed", .22);
        old.put(m + "sprint-speed", .40);
        old.put(j + "horizontal-impulse", .45);
        old.put(j + "vertical-impulse", .42);
        old.put(j + "max-speed", 1.35);
        old.put(j + "cooldown-ticks", 12);
        for (String key : file.defaults().getKeys(true)) {
            if (!old.containsKey(key) && !key.startsWith(z + "point-launch.")
                    && !key.startsWith(w + "wall-run.") && !key.startsWith(w + "ledge-climb.")
                    && !key.equals(j + "momentum-retention") && !key.equals(j + "directional-control")) continue;
            if (file.defaults().isConfigurationSection(key)) continue;
            String actual = key.startsWith(m) ? crawlKey(file, key.substring(w.length()), key.substring(m.length())) : key;
            Object value = file.value(actual);
            if (!file.values().contains(actual) || (value instanceof Number n && old.containsKey(key)
                    && n.doubleValue() == old.get(key).doubleValue())) {
                if (key.equals(m + "normal-speed")
                        && file.decimal(crawlKey(file, "movement.sprint-speed", "sprint-speed"), .01, .8) < .30) continue;
                file.values().set(actual, file.defaults().get(key));
            }
        }
        file.values().set("dynamic-version", 2);
    }

    private static Settings.Traversal traversal(YamlFile a) throws IOException {
        String p = "web-zip.point-launch.", r = "wall-crawl.wall-run.", c = "wall-crawl.ledge-climb.";
        return new Settings.Traversal(
                new Settings.Point(a.integer(p + "activation-window-ticks", 1, 30),
                        a.integer(p + "input-buffer-ticks", 0, 10), a.decimal(p + "activation-distance", .1, 12),
                        a.decimal(p + "forward-impulse", .01, 2), a.decimal(p + "upward-impulse", .01, 2),
                        a.decimal(p + "momentum-retention", 0, 1), a.decimal(p + "max-speed", .1, 3.9),
                        a.integer(p + "cooldown-ticks", 1, 200)),
                new Settings.Run(a.decimal(r + "max-speed",
                        a.decimal(crawlKey(a, "movement.sprint-speed", "sprint-speed"), .01, .8), 1.25), a.decimal(r + "acceleration", .005, .5),
                        a.decimal(r + "deceleration", .005, .5), a.decimal(r + "momentum-retention", 0, 1)),
                new Settings.Climb(a.bool(c + "enabled"), a.decimal(c + "upward-speed", .05, 1),
                        a.decimal(c + "forward-speed", .05, 1), a.integer(c + "max-duration-ticks", 2, 60),
                        a.decimal(c + "minimum-headroom", 0, 1)),
                a.decimal("wall-crawl.wall-jump.momentum-retention", 0, 1),
                a.decimal("wall-crawl.wall-jump.directional-control", 0, 1));
    }

    private static void migrateDynamic(YamlFile file) throws IOException {
        String swing = "web-swing.";
        String agility = "superhuman.agility.";
        Map<String, Object> old = Map.of(
                swing + "max-range", 32.0, swing + "max-rope-length", 32.0,
                swing + "max-speed", 1.65, swing + "cooldown-ticks", 8,
                agility + "movement-speed-multiplier", 1.10, agility + "jump-velocity-multiplier", 1.20,
                agility + "fall-damage-reduction", .75, agility + "air-control.enabled", false);
        for (String key : file.defaults().getKeys(true)) {
            if (file.defaults().isConfigurationSection(key)
                    || !(key.startsWith(swing) || key.startsWith(agility))) {
                continue;
            }
            Object value = file.value(key); // Refuse to replace malformed parent sections.
            if (!file.values().contains(key) || value.equals(old.get(key))) {
                file.values().set(key, file.defaults().get(key));
            }
        }
        file.values().set("dynamic-version", 1);
    }

    private static Settings.Superhuman superhuman(YamlFile abilities) throws IOException {
        String root = "superhuman.";
        String strength = root + "strength.";
        String agility = root + "agility.";
        return new Settings.Superhuman(abilities.bool(root + "enabled"), abilities.bool(root + "enabled-by-default"),
                abilities.bool(root + "pvp.enabled"),
                new StrengthConfig(abilities.bool(strength + "enabled"),
                        abilities.decimal(strength + "damage-multiplier", 1, 3),
                        abilities.decimal(strength + "knockback-multiplier", 1, 2)),
                new AgilityConfig(abilities.bool(agility + "enabled"),
                        abilities.decimal(agility + "movement-speed-multiplier", 1, 1.5),
                        abilities.decimal(agility + "jump-velocity-multiplier", 1, 1.75),
                        abilities.decimal(agility + "fall-damage-reduction", 0, .95),
                        abilities.bool(agility + "air-control.enabled"),
                        abilities.decimal(agility + "air-control.strength", 0, .08),
                        abilities.decimal(agility + "air-control.max-turn-degrees", 0, 15),
                        abilities.decimal(agility + "dive-acceleration", 0, .3),
                        abilities.decimal(agility + "dive-max-fall-speed", .1, 3.9)));
    }

    private static WallCrawlConfig wallCrawl(YamlFile abilities) throws IOException {
        String key = "wall-crawl.";
        double range = abilities.decimal(key + "attach-range", .25, 4);
        String distanceKey = crawlKey(abilities, "traversal.surface-clearance", "surface-distance");
        double distance = abilities.decimal(distanceKey, 0, .25);
        if (distance >= range) {
            throw abilities.invalid(distanceKey, "must be smaller than attach-range");
        }
        if (abilities.bool(key + "surfaces.floors")) {
            throw abilities.invalid(key + "surfaces.floors", "floor traversal is unavailable");
        }
        double normal = abilities.decimal(crawlKey(abilities, "movement.normal-speed", "normal-speed"), .01, .8);
        return new WallCrawlConfig(abilities.bool(key + "enabled"), range, distance, normal,
                abilities.decimal(crawlKey(abilities, "movement.sprint-speed", "sprint-speed"), normal, .8),
                abilities.decimal(crawlKey(abilities, "movement.sneak-speed", "sneak-speed"), .01, normal),
                abilities.decimal(crawlKey(abilities, "movement.acceleration", "acceleration"), .005, .5),
                abilities.decimal(crawlKey(abilities, "movement.deceleration", "deceleration"), .005, .5),
                abilities.decimal(key + "max-adhesion-speed", .005, .25),
                abilities.integer(key + "surface-check-interval", 1, 10),
                abilities.integer(key + "detach-grace-ticks", 0, 20),
                abilities.integer(crawlKey(abilities, "visual.max-particles-per-player", "max-particles-per-player"), 0, 48),
                new WallCrawlConfig.Surfaces(abilities.bool(key + "surfaces.walls"), abilities.bool(key + "surfaces.ceilings")),
                new WallCrawlConfig.Traversal(abilities.bool(key + "traversal.corner-transitions"),
                        abilities.bool(key + "traversal.wall-to-ceiling"), abilities.bool(key + "traversal.ceiling-to-wall"),
                        abilities.decimal(key + "traversal.max-transition-angle", 1, 180),
                        abilities.decimal(key + "traversal.transition-speed", .03, .55)),
                new WallCrawlConfig.WallJump(abilities.bool(key + "wall-jump.enabled"),
                        abilities.decimal(key + "wall-jump.horizontal-impulse", .05, 2),
                        abilities.decimal(key + "wall-jump.vertical-impulse", .05, 2),
                        abilities.integer(key + "wall-jump.cooldown-ticks", 0, 1200),
                        abilities.decimal(key + "wall-jump.max-speed", .1, 3.9)),
                new WallCrawlConfig.Reattach(abilities.integer(key + "reattach.cooldown-ticks", 0, 1200),
                        abilities.bool(key + "reattach.require-surface-change-or-distance")));
    }

    private static String crawlKey(YamlFile abilities, String nested, String legacy) {
        String key = "wall-crawl.";
        return abilities.values().isSet(key + legacy) && !abilities.values().isSet(key + nested)
                ? key + legacy : key + nested;
    }

    private static WebZipConfig webZip(YamlFile abilities) throws IOException {
        String key = "web-zip.";
        double maxRange = abilities.decimal(key + "max-range", 0.1, 128);
        double minRange = abilities.decimal(key + "min-range", 0.1, maxRange);
        double speed = abilities.decimal(key + "max-speed", 0.1, 3.9);
        int duration = abilities.integer(key + "max-duration-ticks", 1, 1200);
        return new WebZipConfig(abilities.bool(key + "enabled"), maxRange, minRange, speed,
                abilities.decimal(key + "max-acceleration", 0.01, 3.9),
                abilities.decimal(key + "max-deceleration", 0.01, 3.9),
                abilities.decimal(key + "arrival-radius", 0.05, 8),
                abilities.decimal(key + "arrival-speed", 0.01, speed), duration,
                abilities.integer(key + "cooldown-ticks", 0, 1200),
                abilities.decimal(key + "safe-clearance", 0.01, 4),
                abilities.integer(key + "stuck-timeout-ticks", 1, duration));
    }

    private static WebBindConfig webBind(YamlFile abilities) throws IOException {
        return new WebBindConfig(
                abilities.bool("web-bind.enabled"),
                abilities.decimal("web-bind.max-range", 1, 64),
                abilities.integer("web-bind.duration-ticks", 1, 1200),
                abilities.integer("web-bind.cooldown-ticks", 0, 1200),
                abilities.integer("web-bind.max-targets-per-player", 1, 256),
                abilities.integer("web-bind.max-active-targets", 1, 256),
                abilities.bool("web-bind.surface-pin.enabled"),
                abilities.decimal("web-bind.surface-pin.max-distance", 0.1, 8),
                abilities.bool("web-bind.targeting.allow-players"),
                abilities.bool("web-bind.targeting.allow-bosses"),
                abilities.bool("web-bind.targeting.require-line-of-sight"));
    }

    private static Settings.WebSwing webSwing(YamlFile abilities) throws IOException {
        double minRope = abilities.decimal("web-swing.min-rope-length", 1, 128);
        double maxRope = abilities.decimal("web-swing.max-rope-length", 1, 128);
        double tolerance = abilities.decimal("web-swing.constraint-tolerance", 0, 0.5);
        if (minRope > maxRope) {
            throw abilities.invalid("web-swing.max-rope-length", "must be at least min-rope-length");
        }
        var physics = new PhysicsConfig(minRope, maxRope, abilities.decimal("web-swing.max-speed", 0.1, 3.9), tolerance);
        return new Settings.WebSwing(
                abilities.bool("web-swing.enabled"),
                abilities.decimal("web-swing.max-range", 1, 128),
                physics,
                abilities.integer("web-swing.cooldown-ticks", 1, 200),
                abilities.integer("web-swing.physics-update-interval", 1, 5),
                abilities.integer("web-swing.visual-update-interval", 1, 20),
                abilities.decimal("web-swing.particle-spacing", 0.1, 8),
                abilities.integer("web-swing.max-particles-per-player", 1, 256),
                abilities.integer("web-swing.global-visual-budget", 1, 4096),
                new pl.majkel.spidercore.physics.SwingControl.Tuning(
                        abilities.decimal("web-swing.pump-acceleration", 0, .4),
                        abilities.decimal("web-swing.pump-curve", .25, 6),
                        abilities.decimal("web-swing.braking-acceleration", 0, .5),
                        abilities.decimal("web-swing.max-steering-angle-per-tick", 0, 20),
                        abilities.decimal("web-swing.reel-speed", 0, .4),
                        abilities.decimal("web-swing.launch-forward-impulse", 0, 1),
                        abilities.decimal("web-swing.launch-upward-impulse", 0, 1),
                        abilities.decimal("web-swing.launch-max-speed", .1, 3.9),
                        abilities.integer("web-swing.launch-cooldown-ticks", 1, 200)));
    }

    private void checkReloadable(YamlFile config, Settings.Core candidate) throws IOException {
        Settings snapshot = current;
        if (snapshot == null) {
            return;
        }
        Settings.Core previous = snapshot.core();
        if (previous.sqliteBusyTimeoutMillis() != candidate.sqliteBusyTimeoutMillis()) {
            throw config.invalid(BUSY_TIMEOUT, "changes require a server restart");
        }
        if (previous.autosaveIntervalTicks() != candidate.autosaveIntervalTicks()) {
            throw config.invalid(AUTOSAVE_INTERVAL, "changes require a server restart");
        }
    }

    private YamlFile read(String filename) throws IOException {
        Path file = folder.resolve(filename);
        byte[] packaged;
        try (var resource = ConfigManager.class.getResourceAsStream("/" + filename)) {
            if (resource == null) {
                throw new IOException("Missing default configuration: " + filename);
            }
            packaged = resource.readAllBytes();
        }

        if (Files.notExists(file)) {
            try {
                Files.write(file, packaged, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            } catch (FileAlreadyExistsException ignored) {
                // A file appeared after the existence check. Read it without replacing it.
            }
        }

        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8);
             Reader defaults = new InputStreamReader(new ByteArrayInputStream(packaged), StandardCharsets.UTF_8)) {
            return new YamlFile(filename, parse(reader, filename), parse(defaults, "default " + filename));
        }
    }

    private static YamlConfiguration parse(Reader reader, String source) throws IOException {
        var configuration = new YamlConfiguration();
        try {
            configuration.load(reader);
            return configuration;
        } catch (InvalidConfigurationException error) {
            throw new IOException(source + ": invalid YAML: " + error.getMessage(), error);
        }
    }

    private record YamlFile(String filename, YamlConfiguration values, YamlConfiguration defaults) {
        Object value(String key) throws IOException {
            ConfigurationSection section = values;
            String[] parts = key.split("\\.");
            for (int index = 0; index < parts.length - 1; index++) {
                String name = parts[index];
                Object value = section.get(name);
                if (value == null) {
                    return defaults.get(key);
                }
                if (!(value instanceof ConfigurationSection child)) {
                    throw invalid(key, "expected a section at " + name);
                }
                section = child;
            }
            Object value = section.get(parts[parts.length - 1]);
            return value == null ? defaults.get(key) : value;
        }

        int integer(String key, int min, int max) throws IOException {
            if (value(key) instanceof Integer number && number >= min && number <= max) {
                return number;
            }
            throw invalid(key, "expected an integer between " + min + " and " + max);
        }

        double decimal(String key, double min, double max) throws IOException {
            if (value(key) instanceof Number number) {
                double decimal = number.doubleValue();
                if (Double.isFinite(decimal) && decimal >= min && decimal <= max) {
                    return decimal;
                }
            }
            throw invalid(key, "expected a finite number between " + min + " and " + max);
        }

        boolean bool(String key) throws IOException {
            if (value(key) instanceof Boolean flag) {
                return flag;
            }
            throw invalid(key, "expected true or false");
        }

        String text(String key) throws IOException {
            if (value(key) instanceof String text && !text.isBlank()) {
                return text;
            }
            throw invalid(key, "expected non-blank text");
        }

        IOException invalid(String key, String reason) {
            return new IOException(filename + " (" + key + "): " + reason);
        }
    }
}
