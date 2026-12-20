package pl.majkel.spidercore;

import java.io.IOException;
import java.util.Map;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ResourcePackTest {
    @Test
    void packagesFormat63AndResolvesTheShooterDefinitionInItsOwnNamespace() throws IOException {
        try (var pack = new ZipFile(System.getProperty("spidercore.resourcePack"))) {
            Map<?, ?> metadata = read(pack, "pack.mcmeta");
            Map<?, ?> packSettings = assertInstanceOf(Map.class, metadata.get("pack"));
            assertEquals(63, packSettings.get("pack_format"));

            var definition = read(pack, "assets/spidercore/items/web_shooter.json");
            var model = assertInstanceOf(Map.class, definition.get("model"));
            assertEquals("minecraft:model", model.get("type"));
            assertEquals("spidercore:item/web_shooter", model.get("model"));

            var placeholder = read(pack, "assets/spidercore/models/item/web_shooter.json");
            assertEquals("minecraft:item/generated", placeholder.get("parent"));
            assertFalse(pack.stream().anyMatch(entry -> entry.getName().startsWith("assets/minecraft/")));
        }
    }

    private static Map<?, ?> read(ZipFile pack, String path) throws IOException {
        var entry = pack.getEntry(path);
        assertNotNull(entry, path);
        var options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        try (var input = pack.getInputStream(entry)) {
            return assertInstanceOf(Map.class, new Yaml(new SafeConstructor(options)).load(input));
        }
    }
}
