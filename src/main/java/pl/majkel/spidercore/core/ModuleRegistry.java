package pl.majkel.spidercore.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ModuleRegistry {
    private final Map<String, SpiderModule> modules = new LinkedHashMap<>();
    private final Deque<SpiderModule> active = new ArrayDeque<>();
    private boolean running;

    public void register(SpiderModule module) {
        if (running) {
            throw new IllegalStateException("Cannot register modules while running");
        }
        String id = module.id();
        if (id.isBlank() || modules.putIfAbsent(id, module) != null) {
            throw new IllegalArgumentException("Invalid or duplicate module id: " + id);
        }
    }

    public void enable() {
        if (running) {
            throw new IllegalStateException("Modules are already running");
        }
        List<SpiderModule> plan = resolveOrder();
        running = true;
        for (SpiderModule module : plan) {
            active.push(module);
            try {
                module.enable();
            } catch (Exception | LinkageError failure) {
                var startupFailure = new IllegalStateException("Could not enable module " + module.id(), failure);
                try {
                    disable();
                } catch (IllegalStateException cleanupFailure) {
                    startupFailure.addSuppressed(cleanupFailure);
                }
                throw startupFailure;
            }
        }
    }

    public void disable() {
        IllegalStateException failures = null;
        while (!active.isEmpty()) {
            SpiderModule module = active.pop();
            try {
                module.disable();
            } catch (Exception | LinkageError failure) {
                if (failures == null) {
                    failures = new IllegalStateException("Could not disable all SpiderCore modules");
                }
                failures.addSuppressed(new IllegalStateException("Could not disable module " + module.id(), failure));
            }
        }
        running = false;
        if (failures != null) {
            throw failures;
        }
    }

    private List<SpiderModule> resolveOrder() {
        var plan = new ArrayList<SpiderModule>();
        var visited = new HashSet<String>();
        var path = new HashSet<String>();
        for (String id : modules.keySet()) {
            visit(id, visited, path, plan);
        }
        return plan;
    }

    private void visit(String id, Set<String> visited, Set<String> path, List<SpiderModule> plan) {
        if (visited.contains(id)) {
            return;
        }
        if (!path.add(id)) {
            throw new IllegalStateException("Cyclic module dependency at " + id);
        }
        SpiderModule module = modules.get(id);
        if (module == null) {
            throw new IllegalStateException("Missing module dependency: " + id);
        }
        for (String dependency : module.dependencies().stream().sorted().toList()) {
            visit(dependency, visited, path, plan);
        }
        path.remove(id);
        visited.add(id);
        plan.add(module);
    }
}
