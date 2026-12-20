package pl.majkel.spidercore.web.zip;

import java.util.Objects;
import java.util.Optional;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebAnchor;
import pl.majkel.spidercore.web.WebRayTracer;

/** Fixed collision surface and validated feet position in the same world. */
public record WebZipTarget(WebAnchor anchor, Vec3 destination) {
    // Standing dimensions (0.6 × 1.8) share the same scale as the crouching width.
    private static final double STANDING_HEIGHT_TO_WIDTH = 3;
    private static final double PROBE_STEP = 0.25;
    private static final int OUTWARD_PROBES = 4;

    public WebZipTarget {
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(destination, "destination");
        if (!destination.isFinite()) {
            throw new IllegalArgumentException("Web Zip destination must be finite");
        }
    }

    public static Optional<WebZipTarget> find(Player player, WebRayTracer tracer, WebZipConfig config) {
        var hit = tracer.trace(player, config.maxRange());
        if (hit.isEmpty()) {
            return Optional.empty();
        }
        var anchor = hit.get();
        var eye = player.getEyeLocation();
        Vec3 eyePosition = new Vec3(eye.getX(), eye.getY(), eye.getZ());
        if (anchor.position().subtract(eyePosition).length() < config.minRange()) {
            return Optional.empty();
        }

        World world = player.getWorld();
        BoundingBox body = bodyRelativeToFeet(player);
        Vec3 normal = normalOf(anchor);
        // Tangentially align the center of the whole body with the hit point. Offset
        // along the normal by its support radius plus the configured surface gap.
        Vec3 center = new Vec3(body.getCenterX(), body.getCenterY(), body.getCenterZ());
        double support = (Math.abs(normal.x()) * body.getWidthX() + Math.abs(normal.y()) * body.getHeight()
                + Math.abs(normal.z()) * body.getWidthZ()) * 0.5;
        Vec3 projected = anchor.position().subtract(center);
        for (int probe = 0; probe <= OUTWARD_PROBES; probe++) {
            double offset = support + config.safeClearance() + probe * PROBE_STEP;
            Vec3 feet = projected.add(normal.multiply(offset));
            if (canOccupy(player, world, translated(body, feet))) {
                return Optional.of(new WebZipTarget(anchor, feet));
            }
        }
        return Optional.empty();
    }

    public Vec3 normal() {
        return normalOf(anchor);
    }

    public boolean isValid(Player player, WebRayTracer tracer) {
        World world = player.getWorld();
        return tracer.isSurfaceValid(world, anchor)
                && canOccupy(player, world, translated(bodyRelativeToFeet(player), destination));
    }

    private static Vec3 normalOf(WebAnchor anchor) {
        return new Vec3(anchor.face().getModX(), anchor.face().getModY(), anchor.face().getModZ());
    }

    private static BoundingBox bodyRelativeToFeet(Player player) {
        var feet = player.getLocation();
        BoundingBox body = player.getBoundingBox().clone().shift(-feet.getX(), -feet.getY(), -feet.getZ());
        // Reserve headroom for standing once the input key is released.
        double standingHeight = STANDING_HEIGHT_TO_WIDTH * Math.max(body.getWidthX(), body.getWidthZ());
        return body.union(new BoundingBox(body.getMinX(), 0, body.getMinZ(),
                body.getMaxX(), standingHeight, body.getMaxZ()));
    }

    private static BoundingBox translated(BoundingBox body, Vec3 feet) {
        return body.clone().shift(feet.x(), feet.y(), feet.z());
    }

    private static boolean canOccupy(Player player, World world, BoundingBox body) {
        return body.getMinY() >= world.getMinHeight() && body.getMaxY() <= world.getMaxHeight()
                && chunksLoaded(world, body) && !player.wouldCollideUsing(body);
    }

    /** Checks the swept body neighborhood before requesting velocity across a chunk boundary. */
    public static boolean pathChunksLoaded(Player player, Vec3 displacement) {
        if (!displacement.isFinite() || displacement.length() > 8) {
            return false;
        }
        BoundingBox body = player.getBoundingBox().clone()
                .expandDirectional(displacement.x(), displacement.y(), displacement.z());
        return chunksLoaded(player.getWorld(), body);
    }

    private static boolean chunksLoaded(World world, BoundingBox body) {
        // Native block collision can inspect blocks immediately surrounding the box.
        int minChunkX = (int) Math.floor(body.getMinX() - 1) >> 4;
        int maxChunkX = (int) Math.floor(body.getMaxX() + 1) >> 4;
        int minChunkZ = (int) Math.floor(body.getMinZ() - 1) >> 4;
        int maxChunkZ = (int) Math.floor(body.getMaxZ() + 1) >> 4;
        for (int x = minChunkX; x <= maxChunkX; x++) {
            for (int z = minChunkZ; z <= maxChunkZ; z++) {
                if (!world.isChunkLoaded(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }
}
