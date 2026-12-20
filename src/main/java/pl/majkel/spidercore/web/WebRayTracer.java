package pl.majkel.spidercore.web;

import java.util.Optional;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import pl.majkel.spidercore.physics.Vec3;

public final class WebRayTracer {
    private static final double MAX_RANGE = 128.0;
    private static final double EPSILON = 1.0e-8;

    public Optional<WebAnchor> trace(Player player, double maxRange) {
        return trace(player.getEyeLocation(), maxRange);
    }

    public Optional<WebAnchor> trace(Location eye, double maxRange) {
        World world = eye.getWorld();
        if (world == null || !Double.isFinite(maxRange) || maxRange <= 0 || maxRange > MAX_RANGE) {
            return Optional.empty();
        }
        Vector origin = eye.toVector();
        Vector direction = eye.getDirection();
        double directionLength = direction.lengthSquared();
        if (!finiteOrigin(origin) || !Double.isFinite(directionLength) || directionLength == 0) {
            return Optional.empty();
        }
        direction.normalize();

        var x = new RayAxis(origin.getX(), direction.getX());
        var y = new RayAxis(origin.getY(), direction.getY());
        var z = new RayAxis(origin.getZ(), direction.getZ());
        int minY = world.getMinHeight();
        int maxY = world.getMaxHeight();
        int checkedChunkX = Integer.MIN_VALUE;
        int checkedChunkZ = Integer.MIN_VALUE;
        double entry = 0;
        while (entry <= maxRange) {
            int chunkX = x.block >> 4;
            int chunkZ = z.block >> 4;
            if (chunkX != checkedChunkX || chunkZ != checkedChunkZ) {
                if (!world.isChunkLoaded(chunkX, chunkZ)) {
                    return Optional.empty();
                }
                checkedChunkX = chunkX;
                checkedChunkZ = chunkZ;
            }
            double boundary = Math.min(x.nextBoundary, Math.min(y.nextBoundary, z.nextBoundary));
            double exit = Math.min(maxRange, boundary);
            Block current = solidCandidate(world, x.block, y.block, z.block, minY, maxY, false);
            // Fences, walls and closed gates can extend into the cell above their own block.
            double vertical = direction.getY();
            double lowestY = origin.getY() + vertical * (vertical < 0 ? exit : entry);
            Block below = lowestY - y.block <= 0.5 + EPSILON
                    ? solidCandidate(world, x.block, y.block - 1, z.block, minY, maxY, true) : null;
            if ((current != null || below != null) && !shapeNeighborhoodLoaded(world, x.block, z.block)) {
                return Optional.empty();
            }
            Collision first = nearer(collision(current, origin, direction, entry, exit),
                    collision(below, origin, direction, entry, exit));
            if (first != null) {
                return first.toAnchor(world);
            }
            if (boundary > maxRange) {
                return Optional.empty();
            }
            x.advanceAt(boundary);
            y.advanceAt(boundary);
            z.advanceAt(boundary);
            entry = boundary;
        }
        return Optional.empty();
    }

    public boolean isValid(World world, WebAnchor anchor) {
        return validAnchorBlock(world, anchor) != null;
    }

    private static Block validAnchorBlock(World world, WebAnchor anchor) {
        if (!anchor.worldId().equals(world.getUID())
                || !world.isChunkLoaded(anchor.chunkX(), anchor.chunkZ())
                || anchor.blockY() < world.getMinHeight() || anchor.blockY() >= world.getMaxHeight()) {
            return null;
        }
        Block block = world.getBlockAt(anchor.blockX(), anchor.blockY(), anchor.blockZ());
        return canAnchor(block) && anchor.blockState().equals(block.getBlockData().getAsString()) ? block : null;
    }

    /** Rechecks the exact attachment surface for a movement target that stops next to it. */
    public boolean isSurfaceValid(World world, WebAnchor anchor) {
        Block block = validAnchorBlock(world, anchor);
        if (block == null || !shapeNeighborhoodLoaded(world, anchor.blockX(), anchor.blockZ())) {
            return false;
        }
        var boxes = block.getCollisionShape().getBoundingBoxes();
        Vector relative = new Vector(anchor.position().x() - anchor.blockX(), anchor.position().y() - anchor.blockY(),
                anchor.position().z() - anchor.blockZ());
        Vector outward = relative.clone().add(anchor.face().getDirection().multiply(EPSILON));
        boolean onFace = false;
        for (BoundingBox box : boxes) {
            if (box.contains(outward)) {
                return false;
            }
            if (onFace(box, relative, anchor.face())) {
                onFace = true;
            }
        }
        return onFace;
    }

    private static boolean onFace(BoundingBox box, Vector point, BlockFace face) {
        if (point.getX() < box.getMinX() - EPSILON || point.getX() > box.getMaxX() + EPSILON
                || point.getY() < box.getMinY() - EPSILON || point.getY() > box.getMaxY() + EPSILON
                || point.getZ() < box.getMinZ() - EPSILON || point.getZ() > box.getMaxZ() + EPSILON) {
            return false;
        }
        double faceError = switch (face) {
            case WEST -> point.getX() - box.getMinX();
            case EAST -> point.getX() - box.getMaxX();
            case DOWN -> point.getY() - box.getMinY();
            case UP -> point.getY() - box.getMaxY();
            case NORTH -> point.getZ() - box.getMinZ();
            case SOUTH -> point.getZ() - box.getMaxZ();
            default -> Double.POSITIVE_INFINITY;
        };
        return Math.abs(faceError) <= EPSILON;
    }

    private static boolean finiteOrigin(Vector origin) {
        double limit = Integer.MAX_VALUE - MAX_RANGE - 2;
        return Math.abs(origin.getX()) < limit && Math.abs(origin.getY()) < limit && Math.abs(origin.getZ()) < limit;
    }

    private static Block solidCandidate(World world, int x, int y, int z, int minY, int maxY, boolean raisedShapeOnly) {
        if (y < minY || y >= maxY) {
            return null;
        }
        Block block = world.getBlockAt(x, y, z);
        if (block.isEmpty()) {
            return null;
        }
        Material type = block.getType();
        if (fluid(type)) {
            return null;
        }
        if (raisedShapeOnly) {
            String name = type.name();
            if (!name.endsWith("_FENCE") && !name.endsWith("_WALL") && !name.endsWith("_FENCE_GATE")) {
                return null;
            }
        }
        return block;
    }

    private static boolean shapeNeighborhoodLoaded(World world, int x, int z) {
        // A state may consult its neighbors for its collision geometry. Keep shape queries
        // away from an unloaded neighbor, including diagonals at chunk corners.
        int minX = (x - 1) >> 4;
        int maxX = (x + 1) >> 4;
        int minZ = (z - 1) >> 4;
        int maxZ = (z + 1) >> 4;
        int centerX = x >> 4;
        int centerZ = z >> 4;
        for (int chunkX = minX; chunkX <= maxX; chunkX++) {
            for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++) {
                if ((chunkX != centerX || chunkZ != centerZ) && !world.isChunkLoaded(chunkX, chunkZ)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean fluid(Material type) {
        return type == Material.WATER || type == Material.LAVA || type == Material.BUBBLE_COLUMN;
    }

    private static boolean canAnchor(Block block) {
        if (block.isEmpty()) {
            return false;
        }
        Material type = block.getType();
        String name = type.name();
        return !fluid(type) && type != Material.MOVING_PISTON && !name.endsWith("SHULKER_BOX");
    }

    private static Collision collision(Block block, Vector origin, Vector direction, double entry, double exit) {
        if (block == null) {
            return null;
        }
        Vector relative = new Vector(origin.getX() - block.getX(), origin.getY() - block.getY(),
                origin.getZ() - block.getZ());
        Collision first = null;
        for (BoundingBox box : block.getCollisionShape().getBoundingBoxes()) {
            if (box.contains(relative)) {
                return new Collision(block, null, 0);
            }
            RayTraceResult hit = box.rayTrace(relative, direction, exit + EPSILON);
            if (hit != null) {
                double distance = hit.getHitPosition().distance(relative);
                if (distance + EPSILON >= entry && distance <= exit + EPSILON) {
                    first = nearer(first, new Collision(block, hit, distance));
                }
            }
        }
        return first;
    }

    private static Collision nearer(Collision current, Collision alternative) {
        if (alternative != null && (current == null || alternative.distance < current.distance)) {
            return alternative;
        }
        return current;
    }

    private record Collision(Block block, RayTraceResult hit, double distance) {
        Optional<WebAnchor> toAnchor(World world) {
            if (hit == null || hit.getHitBlockFace() == null || !canAnchor(block)) {
                return Optional.empty();
            }
            Vector point = hit.getHitPosition();
            Vec3 position = new Vec3(block.getX() + point.getX(), block.getY() + point.getY(), block.getZ() + point.getZ());
            return Optional.of(new WebAnchor(world.getUID(), block.getX(), block.getY(), block.getZ(),
                    hit.getHitBlockFace(), position, block.getBlockData().getAsString()));
        }
    }

    private static final class RayAxis {
        private int block;
        private final int step;
        private final double distancePerCell;
        private double nextBoundary;

        private RayAxis(double origin, double direction) {
            block = (int) Math.floor(origin);
            step = direction > EPSILON ? 1 : direction < -EPSILON ? -1 : 0;
            distancePerCell = step == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / direction);
            nextBoundary = step == 0 ? Double.POSITIVE_INFINITY
                    : ((step > 0 ? block + 1 : block) - origin) / direction;
        }

        private void advanceAt(double boundary) {
            if (nextBoundary <= boundary + EPSILON) {
                block += step;
                nextBoundary += distancePerCell;
            }
        }
    }
}
