package pl.majkel.spidercore.movement;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Owned by the Paper server thread. Absence of a session represents IDLE. */
final class SwingSessionManager {
    private final Map<UUID, SwingSession> active = new LinkedHashMap<>();

    void attach(SwingSession session) {
        SwingSession replaced = active.put(session.playerId, session);
        if (replaced != null) {
            replaced.end();
        }
    }

    SwingSession release(UUID uuid) {
        SwingSession session = active.remove(uuid);
        if (session != null) {
            session.release();
        }
        return session;
    }

    void end(UUID uuid) {
        SwingSession session = active.remove(uuid);
        if (session != null) {
            session.end();
        }
    }

    void endAll() {
        active.values().forEach(SwingSession::end);
        active.clear();
    }

    SwingState state(UUID uuid) {
        SwingSession session = active.get(uuid);
        return session == null ? SwingState.IDLE : session.state();
    }

    int size() {
        return active.size();
    }

    List<SwingSession> snapshot() {
        return List.copyOf(active.values());
    }
}
