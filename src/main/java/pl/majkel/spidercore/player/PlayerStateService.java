package pl.majkel.spidercore.player;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;
import pl.majkel.spidercore.ability.powers.SpiderPowerState;
import pl.majkel.spidercore.data.PlayerRepository;
import pl.majkel.spidercore.data.SpiderPlayer;

/** Session state is confined to the server thread. Repository callbacks only submit results. */
public final class PlayerStateService {
    public enum Status { ABSENT, LOADING, READY, FAILED }

    private final PlayerRepository repository;
    private final Logger logger;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, SpiderPlayer> unsaved = new HashMap<>();
    private final Map<UUID, SpiderPlayer> inFlight = new HashMap<>();
    private final ConcurrentLinkedQueue<Result> results = new ConcurrentLinkedQueue<>();
    private long nextSessionId;

    public PlayerStateService(PlayerRepository repository, Logger logger) {
        this.repository = repository;
        this.logger = logger;
    }

    public void join(UUID uuid, boolean defaultSpiderSense) {
        if (sessions.containsKey(uuid)) {
            return;
        }
        long sessionId = ++nextSessionId;
        sessions.put(uuid, new Session(sessionId));
        repository.loadOrCreate(uuid, defaultSpiderSense).whenComplete((profile, failure) ->
                results.add(new LoadResult(uuid, sessionId, profile, failure)));
    }

    public void quit(UUID uuid) {
        sessions.remove(uuid);
        SpiderPlayer snapshot = unsaved.get(uuid);
        if (snapshot != null) {
            save(snapshot, false);
        }
    }

    public Status status(UUID uuid) {
        Session session = sessions.get(uuid);
        return session == null ? Status.ABSENT : session.status;
    }

    public SpiderPlayer profile(UUID uuid) {
        Session session = sessions.get(uuid);
        return session == null ? null : session.profile;
    }

    public void update(UUID uuid, Set<String> unlockedAbilities, boolean spiderSenseEnabled,
                       Map<String, Long> usageStats) {
        Session session = requireReady(uuid);
        SpiderPlayer current = session.profile;
        if (current.unlockedAbilities().equals(unlockedAbilities)
                && current.spiderSenseEnabled() == spiderSenseEnabled
                && current.usageStats().equals(usageStats)) {
            return;
        }
        var updated = new SpiderPlayer(uuid, current.createdAt(), unlockedAbilities, spiderSenseEnabled,
                usageStats, current.schemaVersion(), Math.incrementExact(current.revision()), current.powerState());
        replaceProfile(session, updated);
    }

    public void updatePowerState(UUID uuid, SpiderPowerState powerState) {
        Session session = requireReady(uuid);
        SpiderPlayer updated = session.profile.withPowerState(powerState);
        if (updated != session.profile) {
            replaceProfile(session, updated);
        }
    }

    private Session requireReady(UUID uuid) {
        Session session = sessions.get(uuid);
        if (session == null || session.status != Status.READY) {
            throw new IllegalStateException("Profile is not ready: " + uuid);
        }
        return session;
    }

    private void replaceProfile(Session session, SpiderPlayer updated) {
        session.profile = updated;
        unsaved.put(updated.uuid(), updated);
    }

    public void applyResults(Predicate<UUID> online) {
        Result result;
        while ((result = results.poll()) != null) {
            switch (result) {
                case LoadResult load -> applyLoad(load, online);
                case SaveResult save -> applySave(save);
            }
        }
    }

    private void applyLoad(LoadResult load, Predicate<UUID> online) {
        Session session = sessions.get(load.uuid());
        if (session == null || session.id != load.sessionId() || !online.test(load.uuid())) {
            return;
        }
        if (load.failure() != null) {
            session.status = Status.FAILED;
            logger.log(Level.WARNING, "Could not load SpiderCore profile " + load.uuid(), load.failure());
            return;
        }
        SpiderPlayer persisted = load.profile();
        SpiderPlayer pending = unsaved.get(load.uuid());
        session.profile = pending != null && pending.revision() > persisted.revision() ? pending : persisted;
        session.status = Status.READY;
    }

    private void applySave(SaveResult save) {
        SpiderPlayer snapshot = save.profile();
        inFlight.remove(snapshot.uuid(), snapshot);
        if (save.success()) {
            unsaved.remove(snapshot.uuid(), snapshot);
        }
    }

    public void autosave() {
        unsaved.values().forEach(snapshot -> save(snapshot, false));
    }

    public void stop() {
        sessions.clear();
        applyResults(uuid -> false);
        unsaved.values().forEach(snapshot -> save(snapshot, true));
        unsaved.clear();
        inFlight.clear();
    }

    private void save(SpiderPlayer snapshot, boolean shuttingDown) {
        UUID uuid = snapshot.uuid();
        if (!shuttingDown && snapshot.equals(inFlight.get(uuid))) {
            return;
        }
        inFlight.put(uuid, snapshot);
        repository.save(snapshot).whenComplete((ignored, failure) -> {
            if (failure != null) {
                logger.log(Level.SEVERE, "Could not save SpiderCore profile " + uuid, failure);
            }
            if (!shuttingDown) {
                results.add(new SaveResult(snapshot, failure == null));
            }
        });
    }

    private static final class Session {
        private final long id;
        private Status status = Status.LOADING;
        private SpiderPlayer profile;

        private Session(long id) {
            this.id = id;
        }
    }

    private sealed interface Result permits LoadResult, SaveResult {}

    private record LoadResult(UUID uuid, long sessionId, SpiderPlayer profile, Throwable failure) implements Result {}

    private record SaveResult(SpiderPlayer profile, boolean success) implements Result {}
}
