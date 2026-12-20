package pl.majkel.spidercore.movement.crawl;

import java.util.Objects;
import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebAnchor;

/** A supported collision face and the gap to maintain between it and the player. */
public record WallCrawlSurface(WebAnchor anchor, double clearance) {
    private static final Vec3 NORTH = new Vec3(0, 0, -1);
    private static final Vec3 SOUTH = new Vec3(0, 0, 1);
    private static final Vec3 EAST = new Vec3(1, 0, 0);
    private static final Vec3 WEST = new Vec3(-1, 0, 0);
    private static final Vec3 DOWN = new Vec3(0, -1, 0);
    private static final double PLANE_TOLERANCE = 1.0e-6;

    public WallCrawlSurface {
        Objects.requireNonNull(anchor, "anchor");
        if ((!isVertical(anchor.face()) && anchor.face() != BlockFace.DOWN)
                || !Double.isFinite(clearance) || clearance < 0) {
            throw new IllegalArgumentException("Invalid wall crawl surface");
        }
    }

    public Vec3 normal() {
        return switch (anchor.face()) {
            case NORTH -> NORTH;
            case SOUTH -> SOUTH;
            case EAST -> EAST;
            case WEST -> WEST;
            case DOWN -> DOWN;
            default -> throw new IllegalStateException("Unsupported crawl face");
        };
    }

    public double gap(BoundingBox body) {
        var face = anchor.position();
        return switch (anchor.face()) {
            case NORTH -> face.z() - body.getMaxZ();
            case SOUTH -> body.getMinZ() - face.z();
            case EAST -> body.getMinX() - face.x();
            case WEST -> face.x() - body.getMaxX();
            case DOWN -> face.y() - body.getMaxY();
            default -> throw new IllegalStateException("Unsupported crawl face");
        };
    }

    boolean contains(WebAnchor hit) {
        return hit.face() == anchor.face() && hit.worldId().equals(anchor.worldId())
                && Math.abs(hit.position().subtract(anchor.position()).dot(normal())) <= PLANE_TOLERANCE;
    }

    static boolean isVertical(BlockFace face) {
        return face == BlockFace.NORTH || face == BlockFace.SOUTH || face == BlockFace.EAST || face == BlockFace.WEST;
    }

    public boolean ceiling() {
        return anchor.face() == BlockFace.DOWN;
    }
}
