package pl.majkel.spidercore.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigManagerTest {
    @TempDir
    Path folder;

    @Test
    void createsDefaultFilesAndLoadsTypedValues() throws IOException {
        var manager = new ConfigManager(folder);
        assertThrows(IllegalStateException.class, manager::current);
        manager.enable();

        assertTrue(Files.isRegularFile(folder.resolve("config.yml")));
        assertTrue(Files.isRegularFile(folder.resolve("abilities.yml")));
        assertTrue(Files.isRegularFile(folder.resolve("messages.yml")));
        assertEquals(5000, manager.current().core().sqliteBusyTimeoutMillis());
        assertEquals(1200, manager.current().core().autosaveIntervalTicks());
        assertTrue(manager.current().abilities().spiderSenseEnabledByDefault());
        assertEquals("MCU Web Shooter", manager.current().messages().render("item-name", Map.of()));
        manager.disable();
        assertThrows(IllegalStateException.class, manager::current);
    }

    @Test
    void usesDefaultsForMissingKeysWithoutOverwritingExistingFiles() throws IOException {
        String core = "database:\n  busy-timeout-ms: 250\n";
        String abilities = "spider-sense:\n  enabled-by-default: false\n";
        Files.writeString(folder.resolve("config.yml"), core);
        Files.writeString(folder.resolve("abilities.yml"), abilities);
        Files.writeString(folder.resolve("messages.yml"), "item-name: Wyrzutnik\n");
        var manager = new ConfigManager(folder);
        manager.enable();

        assertEquals(250, manager.current().core().sqliteBusyTimeoutMillis());
        assertEquals(1200, manager.current().core().autosaveIntervalTicks());
        assertFalse(manager.current().abilities().spiderSenseEnabledByDefault());
        assertEquals("Wyrzutnik", manager.current().messages().render("item-name", Map.of()));
        assertEquals("Przekazano Web Shooter graczowi Alex.",
                manager.current().messages().render("give-success", Map.of("player", "Alex")));
        assertEquals(core, Files.readString(folder.resolve("config.yml")));
        assertEquals(abilities, Files.readString(folder.resolve("abilities.yml")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "database: wrong shape",
        "database: {busy-timeout-ms: '5000'}",
        "database: {busy-timeout-ms: 5000.0}",
        "database: {busy-timeout-ms: 99}",
        "database: {busy-timeout-ms: 30001}"
    })
    void rejectsWrongTypesShapesAndRanges(String invalidYaml) throws IOException {
        Files.writeString(folder.resolve("config.yml"), invalidYaml);
        var manager = new ConfigManager(folder);
        IOException error = assertThrows(IOException.class, manager::enable);

        assertTrue(error.getMessage().contains("config.yml (database.busy-timeout-ms)"));
        assertThrows(IllegalStateException.class, manager::current);
    }

    @Test
    void rejectsInvalidReloadAndPublishesAllValidChangesTogether() throws IOException {
        var manager = new ConfigManager(folder);
        manager.enable();
        Settings before = manager.current();
        Files.writeString(folder.resolve("abilities.yml"), "spider-sense: {enabled-by-default: false}\n");
        Files.writeString(folder.resolve("messages.yml"), "stats: [\n");

        IOException syntax = assertThrows(IOException.class, manager::reload);
        assertTrue(syntax.getMessage().contains("messages.yml"));
        assertSame(before, manager.current());

        Files.writeString(folder.resolve("messages.yml"), "give-success: 'Otrzymał {spelr}.'\n");
        IOException placeholder = assertThrows(IOException.class, manager::reload);
        assertTrue(placeholder.getMessage().contains("messages.yml (give-success)"));
        assertSame(before, manager.current());

        Files.writeString(folder.resolve("messages.yml"), "give-success: 'Otrzymał {player}.'\n");
        manager.reload();

        assertFalse(manager.current().abilities().spiderSenseEnabledByDefault());
        assertEquals("Otrzymał {literal}$x\\y.",
                manager.current().messages().render("give-success", Map.of("player", "{literal}$x\\y")));
        assertTrue(before.abilities().spiderSenseEnabledByDefault());
    }

    @Test
    void doesNotAcceptQuotedBoolean() throws IOException {
        Files.writeString(folder.resolve("abilities.yml"), "spider-sense: {enabled-by-default: 'false'}\n");
        var manager = new ConfigManager(folder);

        IOException error = assertThrows(IOException.class, manager::enable);
        assertTrue(error.getMessage().contains("abilities.yml (spider-sense.enabled-by-default)"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"database: {busy-timeout-ms: 6000}", "profiles: {autosave-interval-ticks: 300}"})
    void requiresRestartForActiveCoreSettings(String yaml) throws IOException {
        var manager = new ConfigManager(folder);
        manager.enable();
        Settings before = manager.current();
        Files.writeString(folder.resolve("config.yml"), yaml);

        IOException error = assertThrows(IOException.class, manager::reload);
        assertTrue(error.getMessage().contains("server restart"));
        assertSame(before, manager.current());
    }
}
