package pl.majkel.spidercore;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class PluginJarTest {
    private static final String MAIN = "pl.majkel.spidercore.SpiderCorePlugin";

    @Test
    void packagesPluginDescriptorWithResolvedVersion() throws IOException {
        try (JarFile jar = openPluginJar()) {
            var descriptor = jar.getJarEntry("plugin.yml");
            assertNotNull(descriptor, "Paper expects plugin.yml at the archive root");

            var options = new LoaderOptions();
            options.setAllowDuplicateKeys(false);
            try (var input = jar.getInputStream(descriptor)) {
                var yaml = new Yaml(new SafeConstructor(options));
                Map<?, ?> metadata = assertInstanceOf(Map.class, yaml.load(input));
                assertEquals("SpiderCore", metadata.get("name"));
                assertEquals(System.getProperty("spidercore.version"), metadata.get("version"));
                assertEquals("1.21.6", metadata.get("api-version"));
                assertEquals(MAIN, metadata.get("main"));
                assertFalse(metadata.containsKey("depend"), "SpiderCore requires no other plugins");
                assertEquals(List.of("org.xerial:sqlite-jdbc:3.50.3.0"), metadata.get("libraries"));
                Map<?, ?> commands = assertInstanceOf(Map.class, metadata.get("commands"));
                assertNotNull(commands.get("spider"));
                Map<?, ?> permissions = assertInstanceOf(Map.class, metadata.get("permissions"));
                assertEquals("op", assertInstanceOf(Map.class, permissions.get("spidercore.admin")).get("default"));
            }
        }
    }

    @Test
    void packagesEntryPointCompiledForJava21() throws IOException {
        try (JarFile jar = openPluginJar()) {
            var entryPoint = jar.getJarEntry(MAIN.replace('.', '/') + ".class");
            assertNotNull(entryPoint, "The main class must be present in the plugin archive");

            try (var input = new DataInputStream(jar.getInputStream(entryPoint))) {
                assertEquals(0xCAFEBABE, input.readInt());
                input.readUnsignedShort(); // Class file minor version
                assertEquals(65, input.readUnsignedShort(), "Java 21 class file major version");
            }
        }
    }

    @Test
    void keepsPaperAndTestDependenciesOutOfPluginJar() throws IOException {
        try (JarFile jar = openPluginJar()) {
            assertFalse(jar.stream()
                    .map(entry -> entry.getName())
                    .anyMatch(name -> name.startsWith("org/bukkit/")
                            || name.startsWith("io/papermc/")
                            || name.startsWith("org/junit/")
                            || name.startsWith("org/mockito/")
                            || name.startsWith("org/sqlite/")
                            || name.startsWith("org/yaml/")));
        }
    }

    @Test
    void packagesAllThreeDefaults() throws IOException {
        try (JarFile jar = openPluginJar()) {
            for (String file : List.of("config.yml", "abilities.yml", "messages.yml")) {
                assertNotNull(jar.getJarEntry(file), file);
            }
        }
    }

    private static JarFile openPluginJar() throws IOException {
        return new JarFile(System.getProperty("spidercore.jar"));
    }
}
