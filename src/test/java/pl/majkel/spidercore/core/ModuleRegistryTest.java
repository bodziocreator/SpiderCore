package pl.majkel.spidercore.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModuleRegistryTest {
    private final ModuleRegistry registry = new ModuleRegistry();
    private final List<String> calls = new ArrayList<>();

    @Test
    void enablesDependenciesBeforeDependentsAndStopsInReverseOrder() {
        registry.register(module("commands", Set.of("players"), false, false));
        registry.register(module("players", Set.of("config"), false, false));
        registry.register(module("config", Set.of(), false, false));
        registry.enable();
        registry.disable();
        registry.disable();
        assertEquals(List.of("+config", "+players", "+commands", "-commands", "-players", "-config"), calls);
    }

    @Test
    void missingAndCyclicDependenciesPreventAllStartupEffects() {
        registry.register(module("ok", Set.of(), false, false));
        registry.register(module("a", Set.of("b"), false, false));
        assertTrue(assertThrows(IllegalStateException.class, registry::enable).getMessage().contains("Missing"));
        registry.register(module("b", Set.of("a"), false, false));
        assertTrue(assertThrows(IllegalStateException.class, registry::enable).getMessage().contains("Cyclic"));
        assertTrue(calls.isEmpty());
    }

    @Test
    void duplicateRegistrationFailsAndRegistrationWhileRunningIsRejected() {
        var module = module("configuration", Set.of(), false, false);
        registry.register(module);
        assertThrows(IllegalArgumentException.class, () -> registry.register(module));
        registry.enable();
        assertThrows(IllegalStateException.class, registry::enable);
        assertThrows(IllegalStateException.class, () -> registry.register(module));
        registry.disable();
    }

    @Test
    void rollsBackPartiallyEnabledModuleAndKeepsCleaningAfterFailure() {
        registry.register(module("first", Set.of(), false, false));
        registry.register(module("second", Set.of("first"), true, true));
        registry.register(module("third", Set.of("second"), false, false));
        var failure = assertThrows(IllegalStateException.class, registry::enable);
        assertTrue(failure.getMessage().contains("second"));
        assertEquals(1, failure.getSuppressed().length);
        assertEquals(List.of("+first", "+second", "-second", "-first"), calls);
    }

    @Test
    void completesReverseShutdownEvenWhenMultipleModulesFail() {
        registry.register(module("first", Set.of(), false, true));
        registry.register(module("second", Set.of("first"), false, true));
        registry.enable();
        var failure = assertThrows(IllegalStateException.class, registry::disable);
        assertEquals(2, failure.getSuppressed().length);
        assertEquals(List.of("+first", "+second", "-second", "-first"), calls);
    }

    private SpiderModule module(String id, Set<String> dependencies, boolean failEnable, boolean failDisable) {
        return new SpiderModule() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public Set<String> dependencies() {
                return dependencies;
            }

            @Override
            public void enable() throws Exception {
                calls.add("+" + id);
                if (failEnable) {
                    throw new Exception("Startup failed");
                }
            }

            @Override
            public void disable() throws Exception {
                calls.add("-" + id);
                if (failDisable) {
                    throw new Exception("Cleanup failed");
                }
            }
        };
    }
}
