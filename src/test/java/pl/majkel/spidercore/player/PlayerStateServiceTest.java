package pl.majkel.spidercore.player;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import pl.majkel.spidercore.ability.powers.SpiderPowerState;
import pl.majkel.spidercore.data.PlayerRepository;
import pl.majkel.spidercore.data.SpiderPlayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PlayerStateServiceTest {
    private final UUID uuid = UUID.randomUUID();
    private final ControlledRepository repository = new ControlledRepository();
    private final PlayerStateService state = new PlayerStateService(repository, Logger.getAnonymousLogger());

    @Test
    void rejectsLateLoadFromPreviousLogin() {
        state.join(uuid, true);
        assertEquals(PlayerStateService.Status.LOADING, state.status(uuid));
        state.quit(uuid);
        state.join(uuid, false);
        var latest = snapshot(1);
        repository.loads.get(1).complete(latest);
        repository.loads.getFirst().complete(snapshot(0));
        state.applyResults(id -> true);
        assertSame(latest, state.profile(uuid));
        assertEquals(PlayerStateService.Status.READY, state.status(uuid));
    }

    @Test
    void skipsInstallationForOfflinePlayerAndExposesLoadFailure() {
        state.join(uuid, true);
        repository.loads.getFirst().complete(snapshot(0));
        state.applyResults(id -> false);
        assertNull(state.profile(uuid));
        state.quit(uuid);
        assertEquals(PlayerStateService.Status.ABSENT, state.status(uuid));

        state.join(uuid, true);
        repository.loads.get(1).completeExceptionally(new IllegalStateException("database unavailable"));
        state.applyResults(id -> true);
        assertEquals(PlayerStateService.Status.FAILED, state.status(uuid));
        assertThrows(IllegalStateException.class, () -> state.update(uuid, Set.of(), true, Map.of()));
    }

    @Test
    void retainsFailedWriteWhenPlayerRejoinsAndRetriesAtAutosave() {
        load(snapshot(0));
        state.update(uuid, Set.of("web_swing"), false, Map.of("web_swing", 4L));
        SpiderPlayer updated = state.profile(uuid);
        state.quit(uuid);
        assertNull(state.profile(uuid));
        state.join(uuid, true);
        repository.saves.getFirst().completion.completeExceptionally(new IllegalStateException("busy"));
        repository.loads.get(1).complete(snapshot(0));
        state.applyResults(id -> true);
        assertSame(updated, state.profile(uuid));
        state.autosave();
        assertEquals(updated, repository.saves.get(1).profile);
    }

    @Test
    void acknowledgementOfOlderSnapshotCannotEraseNewerUpdate() {
        load(snapshot(0));
        state.update(uuid, Set.of(), false, Map.of("web_zip", 1L));
        state.autosave();
        state.update(uuid, Set.of(), false, Map.of("web_zip", 2L));
        repository.saves.getFirst().completion.complete(null);
        state.applyResults(id -> true);
        state.stop();
        assertEquals(2, repository.saves.get(1).profile.revision());
        assertEquals(Map.of("web_zip", 2L), repository.saves.get(1).profile.usageStats());
        assertNull(state.profile(uuid));
    }

    @Test
    void requeuesLatestPendingSnapshotDuringShutdown() {
        load(snapshot(0));
        state.update(uuid, Set.of(), false, Map.of());
        state.autosave();
        state.autosave();
        assertEquals(1, repository.saves.size());
        state.stop();
        assertEquals(2, repository.saves.size());
        assertEquals(repository.saves.getFirst().profile, repository.saves.getLast().profile);
    }

    @Test
    void tracksPowerPreferencesAndOtherChangesInOneRevisionSequence() {
        load(snapshot(0));
        SpiderPowerState preferred = SpiderPowerState.DEFAULT.withStrength(false).withEnabled(true);
        state.updatePowerState(uuid, preferred);
        SpiderPlayer updated = state.profile(uuid);
        assertEquals(1, updated.revision());
        state.updatePowerState(uuid, preferred);
        assertSame(updated, state.profile(uuid));

        state.update(uuid, Set.of("web_swing"), false, Map.of("web_swing", 1L));
        assertEquals(preferred, state.profile(uuid).powerState());
        assertEquals(2, state.profile(uuid).revision());
        state.quit(uuid);
        assertEquals(preferred, repository.saves.getFirst().profile.powerState());
        assertEquals(2, repository.saves.getFirst().profile.revision());
        assertNull(state.profile(uuid));
    }

    @Test
    void rejectsChangingPreferencesBeforeTheProfileIsReady() {
        state.join(uuid, true);
        assertThrows(IllegalStateException.class,
                () -> state.updatePowerState(uuid, SpiderPowerState.DEFAULT.withEnabled(false)));
        assertEquals(0, repository.saves.size());
    }

    private void load(SpiderPlayer profile) {
        state.join(uuid, true);
        repository.loads.getFirst().complete(profile);
        state.applyResults(id -> true);
    }

    private SpiderPlayer snapshot(long revision) {
        return new SpiderPlayer(uuid, Instant.EPOCH, Set.of(), true, Map.of(), 1, revision);
    }

    private static final class ControlledRepository implements PlayerRepository {
        private final ArrayList<CompletableFuture<SpiderPlayer>> loads = new ArrayList<>();
        private final ArrayList<Save> saves = new ArrayList<>();

        @Override
        public CompletableFuture<SpiderPlayer> loadOrCreate(UUID id, boolean defaultSpiderSense) {
            var result = new CompletableFuture<SpiderPlayer>();
            loads.add(result);
            return result;
        }

        @Override
        public CompletableFuture<Void> save(SpiderPlayer profile) {
            var result = new CompletableFuture<Void>();
            saves.add(new Save(profile, result));
            return result;
        }
    }

    private record Save(SpiderPlayer profile, CompletableFuture<Void> completion) {}
}
