package pl.majkel.spidercore.config;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import pl.majkel.spidercore.ability.agility.AgilityConfig;
import pl.majkel.spidercore.ability.strength.StrengthConfig;
import pl.majkel.spidercore.physics.PhysicsConfig;
import pl.majkel.spidercore.movement.crawl.WallCrawlConfig;
import pl.majkel.spidercore.web.bind.WebBindConfig;
import pl.majkel.spidercore.web.zip.WebZipConfig;

public record Settings(Core core, Abilities abilities, Messages messages) {
    public record Core(int sqliteBusyTimeoutMillis, int autosaveIntervalTicks) {
    }

    public record Abilities(boolean spiderSenseEnabledByDefault, WebSwing webSwing, WebBindConfig webBind,
                            WebZipConfig webZip, WallCrawlConfig wallCrawl, Superhuman superhuman, Traversal traversal) {
        public Abilities(boolean sense, WebSwing swing, WebBindConfig bind, WebZipConfig zip,
                         WallCrawlConfig crawl, Superhuman powers) {
            this(sense, swing, bind, zip, crawl, powers, Traversal.DEFAULT);
        }
    }

    public record Traversal(Point point, Run run, Climb climb, double jumpRetention, double direction) {
        public static final Traversal DEFAULT = new Traversal(
                    new Point(6, 3, 4, .5, .6, .85, 2.4, 12), new Run(.8, .10, .12, .8),
                    new Climb(true, .38, .42, 16, .10), .75, .35);
    }
    public record Point(int window, int buffer, double distance, double forward, double up,
                        double retention, double limit, int cooldown) {}
    public record Run(double speed, double acceleration, double deceleration, double retention) {}
    public record Climb(boolean enabled, double up, double forward, int duration, double headroom) {
    }

    public record Superhuman(boolean enabled, boolean enabledByDefault, boolean pvpEnabled,
                            StrengthConfig strength, AgilityConfig agility) {
    }

    public record WebSwing(boolean enabled, double maxRange, PhysicsConfig physics, int cooldownTicks,
                           int physicsUpdateInterval, int visualUpdateInterval, double particleSpacing,
                           int maxParticlesPerPlayer, int globalVisualBudget, pl.majkel.spidercore.physics.SwingControl.Tuning control) {
        public WebSwing(boolean enabled, double range, PhysicsConfig physics, int cooldown, int interval,
                        int visuals, double spacing, int cap, int budget) {
            this(enabled, range, physics, cooldown, interval, visuals, spacing, cap, budget,
                    new pl.majkel.spidercore.physics.SwingControl.Tuning(.075, 2, .10, 4, .18, .22, .28, 2.3, 8));
        }
    }

    public static final class Messages {
        private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-z][a-z-]*)\\}");

        private final Map<String, String> templates;

        Messages(Map<String, String> templates) {
            this.templates = Map.copyOf(templates);
        }

        static boolean hasPlaceholders(String template, Set<String> expected) {
            Matcher matcher = PLACEHOLDER.matcher(template);
            var actual = new HashSet<String>();
            for (MatchResult placeholder : matcher.results().toList()) {
                actual.add(placeholder.group(1));
            }
            String text = matcher.reset().replaceAll("");
            return actual.equals(expected) && text.indexOf('{') < 0 && text.indexOf('}') < 0;
        }

        public String render(String key, Map<String, String> placeholders) {
            String template = templates.get(key);
            if (template == null) {
                throw new IllegalArgumentException("Unknown message key: " + key);
            }
            return PLACEHOLDER.matcher(template).replaceAll(match -> {
                String argument = match.group(1);
                String value = placeholders.get(argument);
                if (value == null) {
                    throw new IllegalArgumentException("Missing message placeholder {" + argument + "} for " + key);
                }
                return Matcher.quoteReplacement(value);
            });
        }
    }
}
