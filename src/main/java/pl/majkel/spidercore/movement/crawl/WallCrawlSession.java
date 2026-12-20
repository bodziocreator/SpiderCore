package pl.majkel.spidercore.movement.crawl;

import java.util.UUID;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import pl.majkel.spidercore.physics.Vec3;

final class WallCrawlSession {
    private static final NamespacedKey RESTORE_GRAVITY = new NamespacedKey("spidercore", "wall_crawl_restore_gravity");
    final Player player;
    final UUID worldId;
    final int startTick;
    final boolean previousGravity;
    WallCrawlSurface surface;
    SurfaceFrame frame;
    TraversalStep traversal;
    LedgeProbe.Target climb;
    int climbStart;
    boolean climbBlocked;
    boolean running;
    Vec3 lastFeet;
    int feetTick;
    WallCrawlPhysics.Input input;
    final NativeStrafeEstimate strafe = new NativeStrafeEstimate();
    Vec3 velocity;
    Vec3 lastPosition;
    int lastSurfaceCheck;
    int missingTicks;
    int transitionRetryTick;
    private boolean ownsGravity;

    WallCrawlSession(Player player, WallCrawlSurface surface, int tick) {
        this.player = player;
        this.surface = surface;
        worldId = surface.anchor().worldId();
        startTick = lastSurfaceCheck = transitionRetryTick = tick;
        previousGravity = player.hasGravity();
        var keys = player.getCurrentInput();
        input = WallCrawlService.input(keys);
        var current = player.getVelocity();
        velocity = new Vec3(current.getX(), current.getY(), current.getZ());
        var position = player.getLocation();
        lastPosition = new Vec3(position.getX(), position.getY(), position.getZ());
        double yaw = Math.toRadians(position.getYaw());
        Vec3 heading = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        frame = SurfaceFrame.create(surface.normal(), surface.normal().y() == 0 ? new Vec3(0, 1, 0) : heading);
    }

    void attach() {
        if (previousGravity) {
            player.getPersistentDataContainer().set(RESTORE_GRAVITY, PersistentDataType.BYTE, (byte) 1);
            ownsGravity = true;
            player.setGravity(false);
        }
    }

    void close() {
        if (ownsGravity) {
            recover(player);
            ownsGravity = false;
        }
    }

    static void recover(Player player) {
        var data = player.getPersistentDataContainer();
        if (data.has(RESTORE_GRAVITY, PersistentDataType.BYTE)) {
            if (!player.hasGravity()) {
                player.setGravity(true);
            }
            data.remove(RESTORE_GRAVITY);
        }
    }
}
