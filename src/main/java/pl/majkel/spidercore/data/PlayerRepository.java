package pl.majkel.spidercore.data;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public interface PlayerRepository {
    CompletableFuture<SpiderPlayer> loadOrCreate(UUID id, boolean defaultSpiderSense);

    CompletableFuture<Void> save(SpiderPlayer profile);
}
