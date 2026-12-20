package pl.majkel.spidercore.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.majkel.spidercore.web.zip.WebZipConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WebZipConfigTest {
    @TempDir Path folder;

    @Test
    void existingInstallationUsesZipDefaults() throws IOException {
        Files.writeString(folder.resolve("abilities.yml"), "web-bind:\n  enabled: true\n");
        var config = new ConfigManager(folder);
        config.enable();
        assertEquals(WebZipConfig.defaults(), config.current().abilities().webZip());
    }

    @Test
    void rejectsNonFiniteAndInconsistentLimitsWithoutPublishing() throws IOException {
        var config = new ConfigManager(folder);
        config.enable();
        var initial = config.current();
        for (String invalid : new String[]{"  max-speed: .nan\n", "  max-range: .inf\n",
                "  min-range: 33\n", "  arrival-speed: 1.5\n", "  max-acceleration: 0\n",
                "  safe-clearance: -1\n", "  stuck-timeout-ticks: 90\n", "  cooldown-ticks: -1\n"}) {
            Files.writeString(folder.resolve("abilities.yml"), "web-zip:\n" + invalid);
            assertThrows(IOException.class, config::reload);
            assertSame(initial, config.current());
        }
    }
}
