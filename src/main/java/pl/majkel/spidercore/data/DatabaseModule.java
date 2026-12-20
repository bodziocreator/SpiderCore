package pl.majkel.spidercore.data;

import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import pl.majkel.spidercore.config.ConfigManager;
import pl.majkel.spidercore.core.SpiderModule;

public final class DatabaseModule implements SpiderModule {
    private final Path file;
    private final ConfigManager config;
    private SqlitePlayerRepository repository;
    private CompletableFuture<Void> initialization;

    public DatabaseModule(Path file, ConfigManager config) {
        this.file = file;
        this.config = config;
    }

    @Override
    public String id() {
        return "database";
    }

    @Override
    public Set<String> dependencies() {
        return Set.of("configuration");
    }

    @Override
    public void enable() {
        repository = new SqlitePlayerRepository(file, config.current().core().sqliteBusyTimeoutMillis());
        initialization = repository.initialize();
    }

    public PlayerRepository repository() {
        return repository;
    }

    public CompletableFuture<Void> initialization() {
        return initialization;
    }

    @Override
    public void disable() throws Exception {
        if (repository != null) {
            try {
                repository.close();
            } finally {
                repository = null;
                initialization = null;
            }
        }
    }
}
