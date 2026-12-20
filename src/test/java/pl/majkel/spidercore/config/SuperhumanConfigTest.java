package pl.majkel.spidercore.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SuperhumanConfigTest {
    @TempDir Path directory;

    @Test
    void defaultsBackfillOlderAbilitiesFiles() throws IOException {
        Files.writeString(directory.resolve("abilities.yml"), "web-swing:\n  enabled: true\n");
        var manager = new ConfigManager(directory);
        manager.enable();
        var settings = manager.current().abilities().superhuman();
        assertTrue(settings.enabledByDefault());
        assertFalse(settings.pvpEnabled());
        assertFalse(settings.agility().airControlEnabled());
        assertEquals(1.25, settings.strength().damageMultiplier());
        assertEquals(.75, settings.agility().fallDamageReduction());
    }

    @Test
    void rejectsInvalidStageSixSettingsAtomically() throws IOException {
        var manager = new ConfigManager(directory);
        manager.enable();
        var original = manager.current();
        for (String invalid : new String[]{"  strength:\n    damage-multiplier: .nan\n",
                "  agility:\n    movement-speed-multiplier: .inf\n",
                "  agility:\n    jump-velocity-multiplier: -1\n",
                "  agility:\n    fall-damage-reduction: 1.01\n",
                "  pvp:\n    enabled: maybe\n"}) {
            Files.writeString(directory.resolve("abilities.yml"), "superhuman:\n" + invalid);
            assertThrows(IOException.class, manager::reload);
            assertSame(original, manager.current());
        }
    }
}
