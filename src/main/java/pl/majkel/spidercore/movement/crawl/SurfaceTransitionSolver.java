package pl.majkel.spidercore.movement.crawl;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebAnchor;

/** Plans a short, collision-checked path around the intersection of two real collision faces. */
public final class SurfaceTransitionSolver {
    private static final double EPSILON = 1.0e-6;
    private static final double EDGE_LOOKAHEAD = .42;
    private static final double SEAM_SAMPLE = .035;
    private static final double DESTINATION_INSET = .19;
    private static final double TURN_ROUNDING = .045;
    private final WallCrawlSurfaceDetector detector;

    public SurfaceTransitionSolver(WallCrawlSurfaceDetector detector) {
        this.detector = detector;
    }

    /** Waypoints are absolute centers of the current player bounding box. */
    public record Route(WallCrawlSurface target, List<Vec3> waypoints, Vec3 edge, boolean convex,
                        WallCrawlSurface sourceEdge, WallCrawlSurface destinationEdge) {
        public Route {
            waypoints = List.copyOf(waypoints);
        }
    }

    public boolean valid(Player player, Route route) {
        return detector.valid(player, route.sourceEdge()) && detector.valid(player, route.destinationEdge())
                && detector.valid(player, route.target());
    }

    public Optional<Route> plan(Player player, WallCrawlSurface current, Vec3 intent, double reach,
                                boolean corners, boolean wallToCeiling, boolean ceilingToWall, double maxAngle) {
        if (intent == null || !intent.isFinite() || !Double.isFinite(reach) || reach <= 0
                || !Double.isFinite(maxAngle) || maxAngle < 90 || !detector.valid(player, current)) {
            return Optional.empty();
        }
        Vec3 normal = current.normal();
        BoundingBox body = player.getBoundingBox();
        Vec3 center = WallCrawlSurfaceDetector.center(body);
        Vec3 tangent = intent.subtract(normal.multiply(intent.dot(normal)));
        for (Vec3 direction : movementAxes(tangent)) {
            var inner = concave(player, body, center, current, direction, reach, corners, wallToCeiling, ceilingToWall);
            if (inner.isPresent()) {
                return inner;
            }
            var outer = convex(player, body, center, current, direction, reach, corners, wallToCeiling, ceilingToWall);
            if (outer.isPresent()) {
                return outer;
            }
        }
        return Optional.empty();
    }

    private Optional<Route> concave(Player player, BoundingBox body, Vec3 center, WallCrawlSurface source, Vec3 along,
                                    double reach, boolean corners, boolean wallToCeiling, boolean ceilingToWall) {
        BlockFace targetFace = face(along.multiply(-1));
        if (!permitted(source, targetFace, corners, wallToCeiling, ceilingToWall)) {
            return Optional.empty();
        }
        World world = player.getWorld();
        double radius = WallCrawlSurfaceDetector.radius(body, along);
        var targetHit = detector.trace(world, center, along, Math.min(reach + radius, radius + EDGE_LOOKAHEAD))
                .filter(hit -> hit.face() == targetFace);
        if (targetHit.isEmpty()) {
            return Optional.empty();
        }
        WallCrawlSurface plane = new WallCrawlSurface(targetHit.get(), source.clearance());
        Vec3 firstNormal = source.normal();
        Vec3 nextNormal = plane.normal();
        Vec3 onSource = project(center, source);
        Vec3 edge = project(onSource, plane);
        var attachedTarget = seam(world, source, plane, edge, along, firstNormal);
        if (attachedTarget.isEmpty()) {
            return Optional.empty();
        }
        Vec3 turn = clearancePoint(body, edge, firstNormal, nextNormal, source.clearance());
        Vec3 finish = turn.add(firstNormal.multiply(DESTINATION_INSET));
        return check(player, body, attachedTarget.get(), List.of(turn, finish), edge, false, reach);
    }

    private Optional<Route> convex(Player player, BoundingBox body, Vec3 center, WallCrawlSurface source, Vec3 along,
                                   double reach, boolean corners, boolean wallToCeiling, boolean ceilingToWall) {
        BlockFace targetFace = face(along);
        if (!permitted(source, targetFace, corners, wallToCeiling, ceilingToWall)) {
            return Optional.empty();
        }
        World world = player.getWorld();
        Vec3 firstNormal = source.normal();
        Vec3 onSource = project(center, source);
        for (double edgeOffset : nearbyEdges(world, source, onSource, along)) {
            Vec3 edge = onSource.add(along.multiply(edgeOffset));
            if (surfaceNear(world, source, edge.add(along.multiply(SEAM_SAMPLE))).isPresent()) {
                continue; // The original plane continues beyond this voxel boundary.
            }
            Vec3 targetPatch = edge.subtract(firstNormal.multiply(SEAM_SAMPLE));
            var hit = detector.trace(world, targetPatch.add(along.multiply(SEAM_SAMPLE)), along.multiply(-1),
                    2 * SEAM_SAMPLE).filter(candidate -> candidate.face() == targetFace);
            if (hit.isEmpty()) {
                continue;
            }
            WallCrawlSurface plane = new WallCrawlSurface(hit.get(), source.clearance());
            if (Math.abs(edge.subtract(hit.get().position()).dot(along)) > EPSILON) {
                continue;
            }
            var target = seam(world, source, plane, edge, along, firstNormal.multiply(-1));
            if (target.isEmpty()) {
                continue;
            }
            Vec3 turn = clearancePoint(body, edge, firstNormal, along, source.clearance());
            double approachLength = turn.subtract(center).dot(along);
            double round = Math.min(TURN_ROUNDING, Math.max(0, approachLength * .25));
            Vec3 first = turn.subtract(along.multiply(round)).add(firstNormal.multiply(round));
            Vec3 second = turn.add(along.multiply(round)).add(firstNormal.multiply(round * .35));
            Vec3 last = edge.add(along.multiply(WallCrawlSurfaceDetector.radius(body, along) + safeGap(source)))
                    .subtract(firstNormal.multiply(DESTINATION_INSET));
            var route = check(player, body, target.get(), List.of(first, second, last), edge, true, reach);
            if (route.isPresent()) {
                return route;
            }
        }
        return Optional.empty();
    }

    private Optional<Seam> seam(World world, WallCrawlSurface source, WallCrawlSurface target, Vec3 edge,
                               Vec3 approach, Vec3 departure) {
        var oldFace = surfaceNear(world, source, edge.subtract(approach.multiply(SEAM_SAMPLE)));
        var newFace = surfaceNear(world, target, edge.add(departure.multiply(SEAM_SAMPLE)));
        if (oldFace.isEmpty() || newFace.isEmpty()
                || !supportsEdge(world, oldFace.get(), edge) || !supportsEdge(world, newFace.get(), edge)) {
            return Optional.empty();
        }
        return Optional.of(new Seam(new WallCrawlSurface(oldFace.get(), source.clearance()),
                new WallCrawlSurface(newFace.get(), source.clearance())));
    }

    private Optional<WebAnchor> surfaceNear(World world, WallCrawlSurface plane, Vec3 point) {
        Vec3 normal = plane.normal();
        return detector.trace(world, point.add(normal.multiply(SEAM_SAMPLE)), normal.multiply(-1), 2 * SEAM_SAMPLE)
                .filter(plane::contains);
    }

    private Optional<Route> check(Player player, BoundingBox body, Seam seam, List<Vec3> path,
                                  Vec3 edge, boolean convex, double reach) {
        var swept = body.clone();
        for (Vec3 point : path) {
            Vec3 step = point.subtract(WallCrawlSurfaceDetector.center(swept));
            if (!WallCrawlSurfaceDetector.canStep(player, swept, step)) {
                return Optional.empty();
            }
            swept.shift(step.x(), step.y(), step.z());
        }
        return detector.probe(player.getWorld(), swept, seam.destination(), reach)
                .map(verified -> new Route(verified, path, edge, convex, seam.source(), seam.destination()));
    }

    private record Seam(WallCrawlSurface source, WallCrawlSurface destination) {}

    private static Vec3 clearancePoint(BoundingBox body, Vec3 edge, Vec3 first, Vec3 second, double clearance) {
        double gap = Math.max(.008, clearance);
        return edge.add(first.multiply(WallCrawlSurfaceDetector.radius(body, first) + gap))
                .add(second.multiply(WallCrawlSurfaceDetector.radius(body, second) + gap));
    }

    private static double safeGap(WallCrawlSurface surface) {
        return Math.max(.008, surface.clearance());
    }

    private static Vec3 project(Vec3 point, WallCrawlSurface plane) {
        Vec3 normal = plane.normal();
        return point.subtract(normal.multiply(point.subtract(plane.anchor().position()).dot(normal)));
    }

    private static List<Vec3> movementAxes(Vec3 direction) {
        var result = new ArrayList<Vec3>(3);
        if (Math.abs(direction.x()) > EPSILON) {
            result.add(new Vec3(Math.signum(direction.x()), 0, 0));
        }
        if (Math.abs(direction.y()) > EPSILON) {
            result.add(new Vec3(0, Math.signum(direction.y()), 0));
        }
        if (Math.abs(direction.z()) > EPSILON) {
            result.add(new Vec3(0, 0, Math.signum(direction.z())));
        }
        result.sort(Comparator.comparingDouble((Vec3 axis) -> axis.dot(direction)).reversed());
        return result;
    }

    private static boolean permitted(WallCrawlSurface from, BlockFace to, boolean corners, boolean wallToCeiling,
                                     boolean ceilingToWall) {
        if (to == BlockFace.DOWN) {
            return !from.ceiling() && wallToCeiling;
        }
        return WallCrawlSurface.isVertical(to) && (from.ceiling() ? ceilingToWall : corners);
    }

    private static BlockFace face(Vec3 normal) {
        if (normal.x() > .5) return BlockFace.EAST;
        if (normal.x() < -.5) return BlockFace.WEST;
        if (normal.z() > .5) return BlockFace.SOUTH;
        if (normal.z() < -.5) return BlockFace.NORTH;
        return normal.y() > .5 ? BlockFace.UP : BlockFace.DOWN;
    }

    private static List<Double> nearbyEdges(World world, WallCrawlSurface source, Vec3 from, Vec3 direction) {
        // The caller has already checked the anchor and shape neighborhood with WebRayTracer.
        WebAnchor anchor = source.anchor();
        var block = world.getBlockAt(anchor.blockX(), anchor.blockY(), anchor.blockZ());
        Vec3 offset = new Vec3(anchor.blockX(), anchor.blockY(), anchor.blockZ());
        var edges = new ArrayList<Double>();
        for (BoundingBox box : block.getCollisionShape().getBoundingBoxes()) {
            if (!containsFace(box, anchor.position().subtract(offset), anchor.face())) {
                continue;
            }
            double localBound = Math.max(new Vec3(box.getMinX(), box.getMinY(), box.getMinZ()).dot(direction),
                    new Vec3(box.getMaxX(), box.getMaxY(), box.getMaxZ()).dot(direction));
            double distance = localBound + offset.subtract(from).dot(direction);
            if (distance >= -.18 && distance <= EDGE_LOOKAHEAD) {
                edges.add(distance);
            }
        }
        edges.sort(Double::compare);
        return edges;
    }

    private static boolean supportsEdge(World world, WebAnchor anchor, Vec3 intersection) {
        // The supporting ray already checked that this block's shape neighborhood is loaded.
        var block = world.getBlockAt(anchor.blockX(), anchor.blockY(), anchor.blockZ());
        Vec3 point = intersection.subtract(new Vec3(anchor.blockX(), anchor.blockY(), anchor.blockZ()));
        for (BoundingBox box : block.getCollisionShape().getBoundingBoxes()) {
            if (containsFace(box, point, anchor.face())) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsFace(BoundingBox box, Vec3 point, BlockFace face) {
        if (point.x() < box.getMinX() - EPSILON || point.x() > box.getMaxX() + EPSILON
                || point.y() < box.getMinY() - EPSILON || point.y() > box.getMaxY() + EPSILON
                || point.z() < box.getMinZ() - EPSILON || point.z() > box.getMaxZ() + EPSILON) {
            return false;
        }
        double difference = switch (face) {
            case EAST -> point.x() - box.getMaxX();
            case WEST -> point.x() - box.getMinX();
            case SOUTH -> point.z() - box.getMaxZ();
            case NORTH -> point.z() - box.getMinZ();
            case DOWN -> point.y() - box.getMinY();
            default -> Double.POSITIVE_INFINITY;
        };
        return Math.abs(difference) <= EPSILON;
    }
}
