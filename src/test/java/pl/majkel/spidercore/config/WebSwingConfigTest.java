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

class WebSwingConfigTest {
    @TempDir
    Path folder;

    @Test
    void stageOneAbilitiesFileInheritsNewSettingsAndReloadCanDisableSwing() throws IOException {
        Files.writeString(folder.resolve("abilities.yml"), "spider-sense:\n  enabled-by-default: false\n");
        var manager = new ConfigManager(folder);
        manager.enable();
        var settings = manager.current().abilities().webSwing();
        assertTrue(settings.enabled());
        assertEquals(32, settings.maxRange());
        assertEquals(4, settings.physics().minRopeLength());
        assertEquals(384, settings.globalVisualBudget());
        assertFalse(manager.current().abilities().spiderSenseEnabledByDefault());

        Files.writeString(folder.resolve("abilities.yml"), "web-swing:\n  enabled: false\n");
        manager.reload();
        assertFalse(manager.current().abilities().webSwing().enabled());
    }

    @Test
    void invalidRopeBoundsOrNonfiniteVelocityKeepPreviousSettings() throws IOException {
        var manager = new ConfigManager(folder);
        manager.enable();
        var previous = manager.current();
        Files.writeString(folder.resolve("abilities.yml"), "web-swing:\n  min-rope-length: 12\n  max-rope-length: 4\n");
        assertThrows(IOException.class, manager::reload);
        assertSame(previous, manager.current());

        Files.writeString(folder.resolve("abilities.yml"), "web-swing:\n  max-speed: .inf\n");
        assertThrows(IOException.class, manager::reload);
        assertSame(previous, manager.current());
    }
}
