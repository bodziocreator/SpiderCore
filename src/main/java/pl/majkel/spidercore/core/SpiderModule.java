package pl.majkel.spidercore.core;

import java.util.Set;

public interface SpiderModule {
    String id();

    default Set<String> dependencies() {
        return Set.of();
    }

    void enable() throws Exception;

    void disable() throws Exception;
}
