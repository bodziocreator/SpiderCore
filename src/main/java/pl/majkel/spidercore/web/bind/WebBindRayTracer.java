package pl.majkel.spidercore.web.bind;

import java.util.Optional;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import pl.majkel.spidercore.physics.Vec3;

public final class WebBindRayTracer {
    private static final double HIT_EPSILON = 1.0e-7;
    private final WebBindTargetPolicy targets = new WebBindTargetPolicy();

    public Optional<Hit> trace(Player shooter, WebBindConfig config) {
        Location eye = shooter.getEyeLocation();
        World world = eye.getWorld();
        if (world == null) {
            return Optional.empty();
        }
        Vector direction = eye.getDirection();
        Vector origin = eye.toVector();
        if (!loadedPath(world, origin, origin.clone().add(direction.clone().multiply(config.maxRange())))) {
            return Optional.empty();
        }
        var entityHit = world.rayTraceEntities(eye, direction, config.maxRange(), 0.0,
                candidate -> targets.canAimAt(shooter, candidate, config));
        if (entityHit == null || !(entityHit.getHitEntity() instanceof LivingEntity target)) {
            return Optional.empty();
        }
        Vector point = entityHit.getHitPosition();
        // Player protection always requires a clear shot, independently of the mob setting.
        boolean playerHit = target instanceof Player;
        if ((config.requireLineOfSight() || playerHit) && !clearShot(world, eye, direction, origin, point)) {
            return Optional.empty();
        }
        if (playerHit) {
            Location originalEye = eye.clone();
            var originalBounds = target.getBoundingBox().clone();
            if (!targets.authorize(shooter, target, config)
                    || !originalEye.equals(shooter.getEyeLocation()) || !originalBounds.equals(target.getBoundingBox())
                    || !clearShot(world, originalEye, direction, origin, point)) {
                return Optional.empty();
            }
        } else if (!targets.authorize(shooter, target, config)) {
            return Optional.empty();
        }
        return Optional.of(new Hit(target, point));
    }

    public Optional<WebPinAnchor> pin(Player shooter, LivingEntity target, WebBindConfig config) {
        World world = target.getWorld();
        if (!config.surfacePinEnabled() || world != shooter.getWorld()) {
            return Optional.empty();
        }
        Vector center = target.getBoundingBox().getCenter();
        Vector away = center.clone().subtract(shooter.getEyeLocation().toVector()).setY(0);
        if (away.lengthSquared() < HIT_EPSILON) {
            return Optional.empty();
        }
        away.normalize();
        if (!loadedPath(world, center, center.clone().add(away.clone().multiply(config.maxPinDistance())))) {
            return Optional.empty();
        }
        var hit = world.rayTraceBlocks(center.toLocation(world), away, config.maxPinDistance(),
                FluidCollisionMode.NEVER, true);
        if (hit == null || hit.getHitBlock() == null || hit.getHitBlockFace() == null
                || !isSolidSurface(hit.getHitBlock())) {
            return Optional.empty();
        }
        Block block = hit.getHitBlock();
        Vector point = hit.getHitPosition();
        return Optional.of(new WebPinAnchor(world.getUID(), block.getX(), block.getY(), block.getZ(), hit.getHitBlockFace(),
                new Vec3(point.getX(), point.getY(), point.getZ()), block.getBlockData().getAsString()));
    }

    public boolean isValid(World world, WebPinAnchor anchor) {
        if (!anchor.worldId().equals(world.getUID())) {
            return false;
        }
        var position = new Vector(anchor.blockX(), anchor.blockY(), anchor.blockZ());
        if (!loadedPath(world, position, position)) {
            return false;
        }
        Block block = world.getBlockAt(anchor.blockX(), anchor.blockY(), anchor.blockZ());
        return isSolidSurface(block) && anchor.blockState().equals(block.getBlockData().getAsString());
    }

    private static boolean isSolidSurface(Block block) {
        return !block.isEmpty() && !block.isLiquid() && !block.isPassable();
    }

    private static boolean clearShot(World world, Location eye, Vector direction, Vector origin, Vector point) {
        if (!loadedPath(world, origin, point)) {
            return false;
        }
        double limit = point.distance(origin) + HIT_EPSILON;
        var block = world.rayTraceBlocks(eye, direction, limit, FluidCollisionMode.NEVER, true);
        return block == null || block.getHitPosition().distance(origin) > limit;
    }

    private static boolean loadedPath(World world, Vector start, Vector end) {
        // Guard before Paper's block ray can ask for boundary or neighboring block data.
        int minX = (Math.min(start.getBlockX(), end.getBlockX()) - 1) >> 4;
        int maxX = (Math.max(start.getBlockX(), end.getBlockX()) + 1) >> 4;
        int minZ = (Math.min(start.getBlockZ(), end.getBlockZ()) - 1) >> 4;
        int maxZ = (Math.max(start.getBlockZ(), end.getBlockZ()) + 1) >> 4;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!world.isChunkLoaded(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    public record Hit(LivingEntity target, Vector point) {
    }
}
