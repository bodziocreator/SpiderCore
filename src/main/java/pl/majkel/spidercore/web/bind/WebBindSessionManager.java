package pl.majkel.spidercore.web.bind;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/** Owns active target locks on the Paper server thread. */
final class WebBindSessionManager {
    private final Logger logger;
    private final Map<UUID, WebBindSession> sessions = new LinkedHashMap<>();

    WebBindSessionManager(Logger logger) {
        this.logger = logger;
    }

    boolean tryBind(Player owner, LivingEntity target, int tick, WebBindConfig config, WebPinAnchor pin) {
        UUID ownerId = owner.getUniqueId();
        UUID targetId = target.getUniqueId();
        if (!config.enabled() || sessions.size() >= config.maxActiveTargets()
                || sessions.containsKey(targetId) || ownerId.equals(targetId)
                || !target.isValid() || target.isDead()
                || !owner.getWorld().getUID().equals(target.getWorld().getUID())
                || sessions.values().stream().filter(session -> session.ownerId().equals(ownerId)).count()
                        >= config.maxTargetsPerPlayer()) {
            return false;
        }

        var session = new WebBindSession(ownerId, target, tick, config.durationTicks(), pin);
        try {
            if (!session.apply()) {
                restore(session);
                return false;
            }
        } catch (RuntimeException failure) {
            restore(session);
            logger.log(Level.WARNING,
                    "Could not apply SpiderCore Web Bind to " + targetId, failure);
            return false;
        }
        sessions.put(targetId, session);
        return true;
    }

    List<WebBindSession> snapshot() {
        return List.copyOf(sessions.values());
    }

    boolean contains(UUID targetId) {
        return sessions.containsKey(targetId);
    }

    boolean isEmpty() {
        return sessions.isEmpty();
    }

    WebBindSession end(UUID targetId) {
        WebBindSession session = sessions.remove(targetId);
        if (session != null) {
            restore(session);
        }
        return session;
    }

    List<WebBindSession> endOwned(UUID ownerId) {
        var owned = sessions.values().stream().filter(session -> session.ownerId().equals(ownerId)).toList();
        owned.forEach(session -> end(session.targetId()));
        return owned;
    }

    List<WebBindSession> endAll() {
        List<WebBindSession> active = snapshot();
        sessions.clear();
        active.forEach(this::restore);
        return active;
    }

    private void restore(WebBindSession session) {
        try {
            session.restore();
        } catch (RuntimeException failure) {
            logger.log(Level.WARNING,
                    "Could not restore SpiderCore Web Bind target " + session.targetId(), failure);
        }
    }
}
