package pl.majkel.spidercore.movement.crawl;

import java.util.Objects;
import java.util.Optional;
import org.bukkit.block.BlockFace;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebAnchor;
import pl.majkel.spidercore.web.WebRayTracer;

public final class WallCrawlSurfaceDetector {
    private static final double CONTACT_TOLERANCE = 1.0e-6;
    private static final double[] SUPPORT_HEIGHTS = {0.5, 0.15, 0.85};
    private final WebRayTracer tracer;

    public WallCrawlSurfaceDetector(WebRayTracer tracer) {
        this.tracer = Objects.requireNonNull(tracer, "tracer");
    }

    public Optional<WallCrawlSurface> find(Player player, double reach, double clearance) {
        return find(player, reach, clearance, true, false);
    }

    public Optional<WallCrawlSurface> find(Player player, double reach, double clearance, boolean walls, boolean ceilings) {
        return tracer.trace(player, reach).flatMap(anchor -> acquire(player, anchor, reach, clearance, walls, ceilings));
    }

    /** Acquires the exact endpoint of another movement ability, independent of the current view direction. */
    public Optional<WallCrawlSurface> find(Player player, WebAnchor anchor, double reach, double clearance,
                                          boolean walls, boolean ceilings) {
        if (!tracer.isSurfaceValid(player.getWorld(), anchor)) {
            return Optional.empty();
        }
        return acquire(player, anchor, reach, clearance, walls, ceilings);
    }

    private Optional<WallCrawlSurface> acquire(Player player, WebAnchor anchor, double reach, double clearance,
                                              boolean walls, boolean ceilings) {
        if (!(walls && WallCrawlSurface.isVertical(anchor.face()) || ceilings && anchor.face() == BlockFace.DOWN)) {
            return Optional.empty();
        }
        WallCrawlSurface surface = new WallCrawlSurface(anchor, clearance);
        BoundingBox body = player.getBoundingBox();
        double gap = surface.gap(body);
        Vec3 approach = surface.normal().multiply(clearance - gap);
        if (gap < -CONTACT_TOLERANCE || !canStep(player, body, approach)) {
            return Optional.empty();
        }
        return probe(player.getWorld(), body, surface, reach);
    }

    public Optional<WallCrawlSurface> follow(Player player, WallCrawlSurface previous, double reach) {
        World world = player.getWorld();
        BoundingBox body = player.getBoundingBox();
        if (!world.getUID().equals(previous.anchor().worldId()) || !tracer.isValid(world, previous.anchor())) {
            return Optional.empty();
        }
        return probe(world, body, previous, reach);
    }

    /** Checks whether the proposed step still leaves part of the body supported by the same plane. */
    public Optional<WallCrawlSurface> follow(Player player, WallCrawlSurface previous, double reach, Vec3 step) {
        if (!step.isFinite() || step.length() > 8) {
            return Optional.empty();
        }
        BoundingBox body = player.getBoundingBox().clone().shift(step.x(), step.y(), step.z());
        return probe(player.getWorld(), body, previous, reach);
    }

    /** Native collision check against the conservatively swept full player bounding box. */
    public boolean canStep(Player player, Vec3 step) {
        return canStep(player, player.getBoundingBox(), step);
    }

    public boolean valid(Player player, WallCrawlSurface surface) {
        return tracer.isSurfaceValid(player.getWorld(), surface.anchor());
    }

    public static Vec3 center(Player player) {
        return center(player.getBoundingBox());
    }

    static Vec3 center(BoundingBox body) {
        return new Vec3(body.getCenterX(), body.getCenterY(), body.getCenterZ());
    }

    static double radius(BoundingBox body, Vec3 direction) {
        return (Math.abs(direction.x()) * body.getWidthX() + Math.abs(direction.y()) * body.getHeight()
                + Math.abs(direction.z()) * body.getWidthZ()) * .5;
    }

    Optional<WebAnchor> trace(World world, Vec3 origin, Vec3 direction, double reach) {
        var start = new Location(world, origin.x(), origin.y(), origin.z())
                .setDirection(new Vector(direction.x(), direction.y(), direction.z()));
        return tracer.trace(start, reach);
    }

    static boolean canStep(Player player, BoundingBox body, Vec3 step) {
        if (!step.isFinite() || step.length() > 8) {
            return false;
        }
        BoundingBox swept = body.clone().expandDirectional(step.x(), step.y(), step.z());
        World world = player.getWorld();
        return swept.getMinY() >= world.getMinHeight() && swept.getMaxY() <= world.getMaxHeight()
                && chunksLoaded(world, swept) && !player.wouldCollideUsing(swept);
    }

    Optional<WallCrawlSurface> probe(World world, BoundingBox body, WallCrawlSurface plane, double reach) {
        double gap = plane.gap(body);
        if (!world.getUID().equals(plane.anchor().worldId()) || gap < -CONTACT_TOLERANCE
                || !chunksLoaded(world, body)) {
            return Optional.empty();
        }
        Vec3 normal = plane.normal();
        double bodyRadius = radius(body, normal);
        double planeDistance = gap + bodyRadius;
        // Acquisition already limits the eye ray. The center is much farther from an
        // overhead face than the player's head, so track that face by the body gap.
        if ((plane.ceiling() ? gap : planeDistance) > reach + CONTACT_TOLERANCE) {
            return Optional.empty();
        }
        if (plane.ceiling()) {
            return probeAbove(world, body, plane, planeDistance + CONTACT_TOLERANCE);
        }
        Vector direction = new Vector(-normal.x(), 0, -normal.z());
        Location origin = new Location(world, body.getCenterX(), body.getCenterY(), body.getCenterZ())
                .setDirection(direction);
        for (double height : SUPPORT_HEIGHTS) {
            origin.setY(body.getMinY() + body.getHeight() * height);
            Optional<WebAnchor> hit = tracer.trace(origin, planeDistance + CONTACT_TOLERANCE);
            if (hit.isPresent() && plane.contains(hit.get())) {
                return Optional.of(new WallCrawlSurface(hit.get(), plane.clearance()));
            }
        }
        return Optional.empty();
    }

    private Optional<WallCrawlSurface> probeAbove(World world, BoundingBox body, WallCrawlSurface plane, double reach) {
        Vec3 center = center(body);
        Vec3 up = new Vec3(0, 1, 0);
        var hit = trace(world, center, up, reach).filter(plane::contains);
        if (hit.isPresent()) {
            return hit.map(anchor -> new WallCrawlSurface(anchor, plane.clearance()));
        }
        double x = body.getWidthX() * .35;
        double z = body.getWidthZ() * .35;
        for (int sign : new int[]{-1, 1}) {
            var side = trace(world, center.add(new Vec3(sign * x, 0, 0)), up, reach).filter(plane::contains);
            if (side.isPresent()) {
                return side.map(anchor -> new WallCrawlSurface(anchor, plane.clearance()));
            }
            side = trace(world, center.add(new Vec3(0, 0, sign * z)), up, reach).filter(plane::contains);
            if (side.isPresent()) {
                return side.map(anchor -> new WallCrawlSurface(anchor, plane.clearance()));
            }
        }
        return Optional.empty();
    }

    private static boolean chunksLoaded(World world, BoundingBox body) {
        // Include neighboring block positions that a native collision shape can consult.
        int minX = (int) Math.floor(body.getMinX() - 1) >> 4;
        int maxX = (int) Math.floor(body.getMaxX() + 1) >> 4;
        int minZ = (int) Math.floor(body.getMinZ() - 1) >> 4;
        int maxZ = (int) Math.floor(body.getMaxZ() + 1) >> 4;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!world.isChunkLoaded(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }
}
