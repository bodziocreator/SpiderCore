package pl.majkel.spidercore.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebBindConfigTest {
    @TempDir Path folder;

    @Test
    void defaultsRemainAvailableWithAnOlderAbilitiesFile() throws IOException {
        Files.writeString(folder.resolve("abilities.yml"), "web-swing:\n  enabled: true\n");
        var config = new ConfigManager(folder);
        config.enable();
        var bind = config.current().abilities().webBind();
        assertTrue(bind.enabled());
        assertEquals(20, bind.maxRange());
        assertEquals(100, bind.durationTicks());
        assertEquals(20, bind.cooldownTicks());
        assertEquals(3, bind.maxTargetsPerPlayer());
        assertEquals(50, bind.maxActiveTargets());
        assertEquals(2.5, bind.maxPinDistance());
        assertFalse(bind.allowPlayers());
        assertFalse(bind.allowBosses());
        assertTrue(bind.requireLineOfSight());
    }

    @Test
    void rejectsBadBindLimitsAndOcclusionFlagsAtomically() throws IOException {
        var config = new ConfigManager(folder);
        config.enable();
        var original = config.current();
        for (String invalid : new String[]{"  max-range: .inf\n", "  duration-ticks: 0\n",
                "  cooldown-ticks: -1\n", "  max-active-targets: 5000\n",
                "  surface-pin:\n    max-distance: -3\n", "  targeting:\n    require-line-of-sight: 'false'\n"}) {
            Files.writeString(folder.resolve("abilities.yml"), "web-bind:\n" + invalid);
            assertThrows(IOException.class, config::reload);
            assertSame(original, config.current());
        }
    }
}
