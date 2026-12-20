package pl.majkel.spidercore.movement.crawl;

import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebAnchor;

/** Local roof queries. The same collision rays and loaded-chunk checks serve Zip and Crawl. */
public final class LedgeProbe {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private final WallCrawlSurfaceDetector detector;

    public LedgeProbe(WallCrawlSurfaceDetector detector) { this.detector = detector; }

    public record Target(WebAnchor wall, WebAnchor top, Vec3 inward, Vec3 landing) {}

    public static Vec3 feet(Player player) {
        var box = player.getBoundingBox();
        return new Vec3(box.getCenterX(), box.getMinY(), box.getCenterZ());
    }

    private static BoundingBox standing(Player player, double margin) {
        var box = player.getBoundingBox().clone();
        double extra = Math.max(0, 3 * box.getWidthX() - box.getHeight());
        return box.expandDirectional(0, extra + margin, 0);
    }

    public Target find(Player p, WebAnchor source, double margin) {
        Vec3 pos = feet(p);
        if (source.face() == BlockFace.UP) {
            Vec3 delta = source.position().subtract(pos);
            Vec3 direction = Math.abs(delta.x()) > Math.abs(delta.z())
                    ? new Vec3(Math.signum(delta.x()), 0, 0) : new Vec3(0, 0, Math.signum(delta.z()));
            if (direction.length() < .9) return null;
            Vec3 outside = source.position().subtract(direction.multiply(1.05)).subtract(UP.multiply(.08));
            source = detector.trace(p.getWorld(), outside, direction, 1.1).orElse(null);
        }
        if (source == null || !WallCrawlSurface.isVertical(source.face())) return null;
        Vec3 in = new Vec3(-source.face().getModX(), 0, -source.face().getModZ());
        Vec3 side = new Vec3(-in.z(), 0, in.x());
        var body = standing(p, margin);
        double radius = WallCrawlSurfaceDetector.radius(body, in);
        Vec3 edge = source.position();
        Vec3 above = edge.add(in.multiply(.035)).add(UP.multiply(1.45));
        WebAnchor roof = detector.trace(p.getWorld(), above, UP.multiply(-1), 1.5).orElse(null);
        if (roof == null || roof.face() != BlockFace.UP) return null;
        double height = roof.position().y();
        Vec3 rim = new Vec3(edge.x(), height, edge.z());
        var lip = detector.trace(p.getWorld(), rim.subtract(in.multiply(.12)).subtract(UP.multiply(.045)), in, .2);
        if (lip.isEmpty() || lip.get().face() != source.face()
                || Math.abs(lip.get().position().subtract(rim).dot(in)) > .01) return null;
        Vec3 landing = rim.add(in.multiply(radius + .09)).add(UP.multiply(.06));
        if (!supported(p, landing, in, side, radius)) return null;
        Vec3 shift = landing.subtract(pos);
        if (!WallCrawlSurfaceDetector.canStep(p, body.shift(shift.x(), shift.y(), shift.z()), Vec3.ZERO)) return null;
        return new Target(lip.get(), roof, in, landing);
    }

    private boolean supported(Player p, Vec3 center, Vec3 in, Vec3 side, double radius) {
        for (int i = 0; i < 5; i++) {
            Vec3 sample = i == 4 ? center : center.add(in.multiply((i < 2 ? -1 : 1) * radius))
                    .add(side.multiply((i % 2 == 0 ? -1 : 1) * radius));
            var hit = detector.trace(p.getWorld(), sample.add(UP.multiply(.08)), UP.multiply(-1), .18);
            if (hit.isEmpty() || hit.get().face() != BlockFace.UP
                    || Math.abs(hit.get().position().y() - (center.y() - .06)) > .015) return false;
        }
        return true;
    }

    public boolean valid(Player p, Target edge) {
        if (!detector.valid(p, new WallCrawlSurface(edge.wall(), 0))) return false;
        var refreshed = find(p, edge.wall(), 0);
        return refreshed != null && refreshed.top().blockState().equals(edge.top().blockState())
                && refreshed.landing().subtract(edge.landing()).length() < .01;
    }

    public boolean climbClear(Player p, Target target, double margin) {
        var body = standing(p, margin);
        Vec3 delta = target.landing().subtract(feet(p));
        Vec3 lift = UP.multiply(Math.max(0, delta.y()));
        return WallCrawlSurfaceDetector.canStep(p, body, lift)
                && WallCrawlSurfaceDetector.canStep(p, body.shift(0, lift.y(), 0), delta.subtract(lift));
    }

    /** Conservative swept segments along the launch corridor, including the lip crossing. */
    public boolean launchClear(Player p, Target target, Vec3 v, double margin) {
        double inward = v.dot(target.inward());
        if (inward < .05 || v.y() <= 0) return false;
        double crossing = target.landing().subtract(feet(p)).dot(target.inward()) / inward;
        if (!(crossing > 0 && crossing <= 6)) return false;
        double duration = Math.max(1, crossing + .4);
        int pieces = (int) Math.ceil(duration * v.length() / .22);
        if (pieces < 1 || pieces > 64) return false;
        var body = standing(p, margin);
        Vec3 previous = Vec3.ZERO;
        for (int i = 1; i <= pieces; i++) {
            double t = duration * i / pieces;
            Vec3 next = v.multiply(t).subtract(UP.multiply(.05 * t * t));
            Vec3 step = next.subtract(previous);
            if (!WallCrawlSurfaceDetector.canStep(p, body, step)) return false;
            body.shift(step.x(), step.y(), step.z());
            previous = next;
        }
        return true;
    }
}
