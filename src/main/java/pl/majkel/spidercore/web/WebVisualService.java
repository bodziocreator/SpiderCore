package pl.majkel.spidercore.web;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import pl.majkel.spidercore.physics.Vec3;

/** Emits particles on the server thread against one shared budget per tick. */
public final class WebVisualService {
    private static final Particle.DustOptions ROPE_DUST = new Particle.DustOptions(Color.WHITE, 0.55f);
    private static final Particle.DustOptions SHOT_DUST = new Particle.DustOptions(Color.WHITE, 0.9f);
    private static final Particle.DustOptions IMPACT_DUST = new Particle.DustOptions(Color.WHITE, 1.15f);
    private static final int IMPACT_PARTICLES = 4;
    private static final int RELEASE_PARTICLES = 4;
    private static final double ORIGIN_Y_OFFSET = 0.35;
    private static final double SURFACE_OFFSET = 0.025;
    private static final double NEAR_CAMERA_GAP = 0.9;

    private final Map<UUID, Integer> particlesByPlayer = new HashMap<>();
    private int remaining;
    private int tick;
    private boolean hasTick;

    public void openTick(int currentTick, int globalBudget) {
        if (!hasTick || tick != currentTick) {
            hasTick = true;
            tick = currentTick;
            beginTick(globalBudget);
        }
    }

    public boolean hasBudget() {
        return remaining > 0;
    }

    public void beginTick(int globalBudget) {
        remaining = Math.max(0, globalBudget);
        particlesByPlayer.clear();
    }

    private org.bukkit.Location visibleEyes(Player player, WebAnchor anchor) {
        if (!hasBudget()) return null;
        var eyes = player.getEyeLocation();
        World world = eyes.getWorld();
        return world != null && world.getUID().equals(anchor.worldId()) ? eyes : null;
    }

    public int rope(Player player, WebAnchor anchor, double spacing, int maxPerPlayer) {
        var eyes = visibleEyes(player, anchor);
        if (eyes == null) return 0;
        World world = eyes.getWorld();
        return line(world, player.getUniqueId(), origin(eyes.getX(), eyes.getY(), eyes.getZ()),
                visibleSurface(anchor), spacing, maxPerPlayer, ROPE_DUST);
    }

    public int shot(Player player, WebAnchor anchor, double spacing, int maxPerPlayer) {
        var eyes = visibleEyes(player, anchor);
        if (eyes == null) return 0;
        World world = eyes.getWorld();
        UUID playerId = player.getUniqueId();
        Vec3 surface = visibleSurface(anchor);
        // Przy małym budżecie najważniejszy jest punkt trafienia.
        int impact = puff(world, playerId, surface, IMPACT_PARTICLES, maxPerPlayer, 0.07, IMPACT_DUST);
        return impact + line(world, playerId, origin(eyes.getX(), eyes.getY(), eyes.getZ()),
                surface, spacing * 2.0, maxPerPlayer, SHOT_DUST);
    }

    public int release(Player player, WebAnchor anchor, int maxPerPlayer) {
        var eyes = visibleEyes(player, anchor);
        if (eyes == null) return 0;
        World world = eyes.getWorld();
        return puff(world, player.getUniqueId(), origin(eyes.getX(), eyes.getY(), eyes.getZ()),
                RELEASE_PARTICLES, maxPerPlayer, 0.09, SHOT_DUST);
    }

    public int arrival(Player player, WebAnchor anchor, int maxPerPlayer) {
        World world = player.getWorld();
        if (remaining == 0 || !world.getUID().equals(anchor.worldId())) {
            return 0;
        }
        return puff(world, player.getUniqueId(), visibleSurface(anchor), IMPACT_PARTICLES, maxPerPlayer, 0.07, IMPACT_DUST);
    }

    public int surface(Player player, WebAnchor anchor, int maxPerPlayer, boolean burst) {
        World world = player.getWorld();
        if (remaining == 0 || maxPerPlayer == 0 || !world.getUID().equals(anchor.worldId())) {
            return 0;
        }
        return puff(world, player.getUniqueId(), visibleSurface(anchor), burst ? 4 : 2,
                maxPerPlayer, burst ? 0.10 : 0.045, ROPE_DUST);
    }

    private int line(World world, UUID playerId, Vec3 origin, Vec3 end, double spacing, int cap,
                     Particle.DustOptions dust) {
        Vec3 segment = end.subtract(origin);
        double distance = segment.length();
        if (!Double.isFinite(distance) || distance <= 0.0 || !Double.isFinite(spacing) || spacing <= 0.0) {
            return 0;
        }
        double near = Math.min(distance, NEAR_CAMERA_GAP);
        double visibleLength = distance - near;
        if (cap <= 0) return 0;
        // Spread the available samples over the full line, including distant Swing anchors.
        double effectiveSpacing = Math.max(spacing, visibleLength / cap);
        int count = reserve(playerId, Math.max(1, (int) Math.ceil(visibleLength / effectiveSpacing)), cap);
        for (int i = 0; i < count; i++) {
            double fraction = (near + visibleLength * ((i + 1.0) / count)) / distance;
            world.spawnParticle(Particle.DUST, Math.fma(segment.x(), fraction, origin.x()),
                    Math.fma(segment.y(), fraction, origin.y()), Math.fma(segment.z(), fraction, origin.z()), 1, dust);
        }
        return count;
    }

    private int puff(World world, UUID playerId, Vec3 origin, int desired, int cap, double spread,
                     Particle.DustOptions dust) {
        if (!origin.isFinite()) {
            return 0;
        }
        int count = reserve(playerId, desired, cap);
        if (count > 0) {
            world.spawnParticle(Particle.DUST, origin.x(), origin.y(), origin.z(), count,
                    spread, spread, spread, 0.0, dust, false);
        }
        return count;
    }

    private int reserve(UUID playerId, int desired, int cap) {
        int used = particlesByPlayer.getOrDefault(playerId, 0);
        int count = Math.max(0, Math.min(desired, Math.min(remaining, cap - used)));
        if (count > 0) {
            // Reserve before calling Paper because a failing call may have sent packets already.
            remaining -= count;
            particlesByPlayer.put(playerId, used + count);
        }
        return count;
    }

    private static Vec3 origin(double x, double y, double z) {
        return new Vec3(x, y - ORIGIN_Y_OFFSET, z);
    }

    private static Vec3 visibleSurface(WebAnchor anchor) {
        var face = anchor.face();
        return anchor.position().add(new Vec3(face.getModX() * SURFACE_OFFSET,
                face.getModY() * SURFACE_OFFSET, face.getModZ() * SURFACE_OFFSET));
    }
}
