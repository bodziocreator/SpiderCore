package pl.majkel.spidercore.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.majkel.spidercore.movement.crawl.WallCrawlConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WallCrawlConfigTest {
    @TempDir Path directory;

    @Test
    void installationsWithAnOlderAbilitiesFileReceiveDefaultCrawlSettings() throws IOException {
        Files.writeString(directory.resolve("abilities.yml"), "web-zip:\n  enabled: true\n");
        var config = new ConfigManager(directory);
        config.enable();
        assertEquals(WallCrawlConfig.defaults(), config.current().abilities().wallCrawl());
    }

    @Test
    void reloadRejectsInvalidLimitsWithoutPublishingPartialSettings() throws IOException {
        var config = new ConfigManager(directory);
        config.enable();
        var initial = config.current();
        for (String invalid : new String[]{"  attach-range: .inf\n", "  max-adhesion-speed: .nan\n",
                "  surface-distance: -0.01\n", "  acceleration: 0\n", "  sprint-speed: 0.1\n",
                "  sneak-speed: 0.4\n", "  surface-check-interval: 0\n", "  detach-grace-ticks: -1\n",
                "  max-particles-per-player: 49\n"}) {
            Files.writeString(directory.resolve("abilities.yml"), "wall-crawl:\n" + invalid);
            assertThrows(IOException.class, config::reload);
            assertSame(initial, config.current());
        }
    }

    @Test
    void nestedTraversalSettingsOverrideLegacyValues() throws IOException {
        Files.writeString(directory.resolve("abilities.yml"), """
                wall-crawl:
                  normal-speed: 0.21
                  surface-distance: 0.10
                  movement:
                    normal-speed: 0.25
                  surfaces:
                    ceilings: false
                  traversal:
                    corner-transitions: false
                  wall-jump:
                    horizontal-impulse: 0.6
                  reattach:
                    cooldown-ticks: 18
                """);
        var config = new ConfigManager(directory);
        config.enable();
        var settings = config.current().abilities().wallCrawl();
        assertEquals(.25, settings.normalSpeed());
        assertEquals(.10, settings.surfaceDistance());
        assertEquals(false, settings.surfaces().ceilings());
        assertEquals(false, settings.traversal().cornerTransitions());
        assertEquals(.6, settings.wallJump().horizontalImpulse());
        assertEquals(18, settings.reattach().cooldownTicks());
    }

    @Test
    void invalidAdvancedTraversalValuesLeaveTheLiveSettingsIntact() throws IOException {
        var config = new ConfigManager(directory);
        config.enable();
        var initial = config.current();
        for (String invalid : new String[]{"  surfaces:\n    floors: true\n",
                "  traversal:\n    max-transition-angle: 181\n", "  traversal:\n    transition-speed: .nan\n",
                "  wall-jump:\n    max-speed: .inf\n", "  reattach:\n    cooldown-ticks: -1\n"}) {
            Files.writeString(directory.resolve("abilities.yml"), "wall-crawl:\n" + invalid);
            assertThrows(IOException.class, config::reload);
            assertSame(initial, config.current());
        }
    }
}
