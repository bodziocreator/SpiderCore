package pl.majkel.spidercore.movement.crawl;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.bukkit.util.VoxelShape;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import pl.majkel.spidercore.config.ConfigManager;
import pl.majkel.spidercore.movement.MovementModeManager;
import pl.majkel.spidercore.movement.MovementModeManager.Mode;
import pl.majkel.spidercore.movement.SwingFlightGuard;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebRayTracer;
import pl.majkel.spidercore.web.WebVisualService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.intThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WallCrawlSurfaceDetectorTest {
    private static final BoundingBox FULL = new BoundingBox(0, 0, 0, 1, 1, 1);
    private final UUID worldId = UUID.randomUUID();
    private final World world = mock(World.class);
    private final Player player = mock(Player.class);
    private final Block air = mock(Block.class);
    private final WallCrawlSurfaceDetector detector = new WallCrawlSurfaceDetector(new WebRayTracer());
    private final SurfaceTransitionSolver transitions = new SurfaceTransitionSolver(detector);
    private final List<BoundingBox> solidBoxes = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(world.getUID()).thenReturn(worldId);
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(air.isEmpty()).thenReturn(true);
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenReturn(air);
        when(player.getWorld()).thenReturn(world);
        pose(3.2, 65, 2.5, -90, 0);
    }

    @Test
    void recordsTheShapeFaceAndMeasuresGapFromTheFullBody() {
        wall(4, 2, Material.STONE, FULL);
        var face = detector.find(player, 1.5, .05).orElseThrow();

        assertEquals(worldId, face.anchor().worldId());
        assertEquals(BlockFace.WEST, face.anchor().face());
        assertEquals(new Vec3(-1, 0, 0), face.normal());
        assertEquals(.5, face.gap(player.getBoundingBox()), 1e-8);
        assertEquals(.05, face.clearance(), 1e-8);

        var box = ArgumentCaptor.forClass(BoundingBox.class);
        verify(player).wouldCollideUsing(box.capture());
        assertEquals(2.9, box.getValue().getMinX(), 1e-8);
        assertEquals(3.95, box.getValue().getMaxX(), 1e-8);
        assertEquals(1.8, box.getValue().getHeight(), 1e-8);
    }

    @Test
    void recordsTheInsetFaceOfACollisionShape() {
        wall(4, 2, Material.OAK_STAIRS, new BoundingBox(.5, 0, 0, 1, 1, 1));
        var surface = detector.find(player, 1.5, .05).orElseThrow();
        assertEquals(4.5, surface.anchor().position().x(), 1e-8);
        assertEquals(1.0, surface.gap(player.getBoundingBox()), 1e-8);
    }

    @Test
    void rejectsFloorCeilingAndWallsBehindThePlayer() {
        block(3, 64, 2, Material.STONE, FULL);
        block(3, 67, 2, Material.STONE, FULL);
        wall(4, 2, Material.STONE, FULL);
        pose(3.2, 65, 2.5, 0, 90);
        assertTrue(detector.find(player, 2, .05).isEmpty());
        pose(3.2, 65, 2.5, 0, -90);
        assertTrue(detector.find(player, 2, .05).isEmpty());
        pose(3.2, 65, 2.5, 90, 0);
        assertTrue(detector.find(player, 2, .05).isEmpty());
    }

    @Test
    void aBlockedApproachCannotClaimTheWall() {
        wall(4, 2, Material.STONE, FULL);
        when(player.wouldCollideUsing(any(BoundingBox.class))).thenReturn(true);
        assertTrue(detector.find(player, 1.5, .05).isEmpty());
    }

    @Test
    void followsAdjacentBlocksEvenWhenThePlayerTurnsAway() {
        wall(4, 2, Material.STONE, FULL);
        wall(4, 3, Material.BRICKS, FULL);
        var original = detector.find(player, 1.5, .05).orElseThrow();

        pose(3.65, 65, 3.5, 90, 0);
        var updated = detector.follow(player, original, 1.5).orElseThrow();
        assertEquals(3, updated.anchor().blockZ());
        assertEquals(original.normal(), updated.normal());
        assertEquals(.05, updated.gap(player.getBoundingBox()), 1e-8);
    }

    @Test
    void checksForSupportAtThePredictedEdgeWithoutTurningThePlayerAroundACorner() {
        wall(4, 2, Material.STONE, FULL);
        wall(5, 3, Material.STONE, FULL);
        pose(3.65, 65, 2.75, -90, 0);
        var original = detector.find(player, 1.5, .05).orElseThrow();
        assertTrue(detector.follow(player, original, 1.5, new Vec3(0, 0, .15)).isPresent());
        assertTrue(detector.follow(player, original, 1.5, new Vec3(0, 0, .4)).isEmpty());
    }

    @Test
    void aDestroyedSurfaceAndAnUnloadedNeighborAreRejected() {
        wall(4, 2, Material.STONE, FULL);
        var original = detector.find(player, 1.5, .05).orElseThrow();
        when(world.getBlockAt(4, original.anchor().blockY(), 2)).thenReturn(air);
        assertTrue(detector.follow(player, original, 1.5).isEmpty());

        pose(3.2, 65, 15.5, -90, 0);
        wall(4, 15, Material.STONE, FULL);
        when(world.isChunkLoaded(0, 1)).thenReturn(false);
        assertTrue(detector.find(player, 1.5, .05).isEmpty());
        assertFalse(detector.canStep(player, new Vec3(0, 0, .8)));
        verify(world, never()).getBlockAt(anyInt(), anyInt(), intThat(z -> z >= 16));
    }

    @Test
    void checksNativeCollisionAcrossTheEntireSweptBox() {
        assertTrue(detector.canStep(player, new Vec3(0, .2, .4)));

        var box = ArgumentCaptor.forClass(BoundingBox.class);
        verify(player).wouldCollideUsing(box.capture());
        assertEquals(65, box.getValue().getMinY(), 1e-8);
        assertEquals(67, box.getValue().getMaxY(), 1e-8);
        assertEquals(2.2, box.getValue().getMinZ(), 1e-8);
        assertEquals(3.2, box.getValue().getMaxZ(), 1e-8);
    }

    @Test
    void optInCeilingUsesTheActualSlabUndersideAndHeadClearance() {
        block(3, 67, 2, Material.OAK_SLAB, new BoundingBox(0, .5, 0, 1, 1, 1));
        pose(3.2, 65.2, 2.5, 0, -90);
        var underside = detector.find(player, 1.5, .05, false, true).orElseThrow();
        assertEquals(BlockFace.DOWN, underside.anchor().face());
        assertEquals(new Vec3(0, -1, 0), underside.normal());
        assertEquals(67.5, underside.anchor().position().y(), 1e-8);
        assertEquals(.5, underside.gap(player.getBoundingBox()), 1e-8);
        assertTrue(detector.find(player, 1.5, .05, true, false).isEmpty());
    }

    @Test
    void overheadSupportUsesHeadGapAfterAReachableEyeHit() {
        block(3, 68, 2, Material.STONE, FULL);
        pose(3.2, 65, 2.5, 0, -89);
        var underside = detector.find(player, 1.5, .05, false, true).orElseThrow();
        assertEquals(1.2, underside.gap(player.getBoundingBox()), 1e-8);
        assertTrue(detector.follow(player, underside, 1.5).isPresent());
    }

    @Test
    void acquiringExactEndpointDoesNotRequireLookingAtTheTargetButRejectsStaleAnchors() {
        wall(4, 2, Material.STONE, FULL);
        var target = detector.find(player, 1.5, .05).orElseThrow().anchor();
        pose(3.65, 65, 2.5, 90, 0);
        assertTrue(detector.find(player, 1.5, .05).isEmpty());
        assertTrue(detector.find(player, target, 1.5, .05, true, true).isPresent());

        when(world.getBlockAt(target.blockX(), target.blockY(), target.blockZ())).thenReturn(air);
        assertTrue(detector.find(player, target, 1.5, .05, true, true).isEmpty());
    }

    @Test
    void wallTurnsAroundAnExposedConvexEdgeWithoutSweepingThroughThePillar() {
        wall(0, 0, Material.STONE, FULL);
        pose(.86, 65, -.35, 0, 0);
        nativeCollision();
        var north = detector.find(player, 1.5, .05, true, true).orElseThrow();
        var route = transitions.plan(player, north, new Vec3(1, 0, 0), 1.5, true, true, true, 100).orElseThrow();

        assertTrue(route.convex());
        assertEquals(BlockFace.EAST, route.target().anchor().face());
        assertEquals(1, route.edge().x(), 1e-8);
        assertEquals(0, route.edge().z(), 1e-8);
        assertSimulatedRoute(route);
    }

    @ParameterizedTest
    @CsvSource({"0.14,-0.35,0,-1,0,WEST", "1.35,0.86,90,0,1,SOUTH", "0.14,1.35,180,-1,0,WEST"})
    void convexPlanningFollowsTheEnteredAxisRatherThanTheCompass(double x, double z, float yaw,
                                                               double stepX, double stepZ, BlockFace expected) {
        wall(0, 0, Material.STONE, FULL);
        pose(x, 65, z, yaw, 0);
        nativeCollision();
        var source = detector.find(player, 1.5, .05, true, true).orElseThrow();
        var route = transitions.plan(player, source, new Vec3(stepX, 0, stepZ), 1.5,
                true, true, true, 100).orElseThrow();
        assertEquals(expected, route.target().anchor().face());
        assertSimulatedRoute(route);
    }

    @Test
    void wallAndCeilingJoinInBothDirectionsWithFullStandingBoxClearance() {
        wall(0, 2, Material.STONE, FULL);
        block(0, 67, 1, Material.STONE, FULL);
        pose(.5, 65, 1.65, 0, 0);
        nativeCollision();
        var north = detector.find(player, 1.5, .05, true, true).orElseThrow();
        var toCeiling = transitions.plan(player, north, new Vec3(0, 1, 0), 1.5, true, true, true, 100).orElseThrow();

        assertFalse(toCeiling.convex());
        assertEquals(BlockFace.DOWN, toCeiling.target().anchor().face());
        assertSimulatedRoute(toCeiling);
        Vec3 end = toCeiling.waypoints().getLast();
        pose(end.x(), end.y() - .9, end.z(), 0, -90);
        var back = transitions.plan(player, toCeiling.target(), new Vec3(0, 0, 1), 1.5,
                true, true, true, 100).orElseThrow();
        assertEquals(BlockFace.NORTH, back.target().anchor().face());
        assertSimulatedRoute(back);
    }

    @Test
    void refusesToBridgeAnEmptySeam() {
        wall(0, 2, Material.STONE, FULL);
        block(0, 67, 1, Material.OAK_STAIRS, new BoundingBox(0, 0, 0, 1, 1, .9));
        pose(.5, 65, 1.65, 0, 0);
        nativeCollision();
        var north = detector.find(player, 1.5, .05, true, true).orElseThrow();
        assertTrue(transitions.plan(player, north, new Vec3(0, 1, 0), 1.5,
                true, true, true, 100).isEmpty());
    }

    @Test
    void invalidatesThePlannedRouteWhenItsSeamDisappearsBeforeArrival() {
        wall(0, 2, Material.STONE, FULL);
        block(0, 67, 1, Material.STONE, FULL);
        pose(.5, 65, 1.65, 0, 0);
        nativeCollision();
        var north = detector.find(player, 1.5, .05, true, true).orElseThrow();
        var route = transitions.plan(player, north, new Vec3(0, 1, 0), 1.5, true, true, true, 100).orElseThrow();
        assertTrue(transitions.valid(player, route));

        var source = route.sourceEdge().anchor();
        when(world.getBlockAt(source.blockX(), source.blockY(), source.blockZ())).thenReturn(air);
        assertTrue(detector.valid(player, route.target()));
        assertFalse(transitions.valid(player, route));
    }

    @Test
    void flagsAngleAndObstacleCanEachRejectANewFace() {
        wall(0, 0, Material.STONE, FULL);
        pose(.86, 65, -.35, 0, 0);
        nativeCollision();
        var north = detector.find(player, 1.5, .05, true, true).orElseThrow();
        Vec3 right = new Vec3(1, 0, 0);
        assertTrue(transitions.plan(player, north, right, 1.5, false, true, true, 100).isEmpty());
        assertTrue(transitions.plan(player, north, right, 1.5, true, true, true, 89).isEmpty());

        block(1, 65, 0, Material.STONE, FULL);
        assertTrue(transitions.plan(player, north, right, 1.5, true, true, true, 100).isEmpty());
    }

    @Test
    void manualReleaseRequiresBothCooldownAndSeparationForTheSamePlane(@TempDir Path directory)
            throws IOException, ReflectiveOperationException {
        var id = UUID.randomUUID();
        var plugin = mock(JavaPlugin.class);
        var server = mock(Server.class);
        var config = new ConfigManager(directory);
        config.enable();
        var modes = new MovementModeManager();
        var crawl = new WallCrawlService(plugin, config, modes, new WebRayTracer(), new WebVisualService(),
                new SwingFlightGuard(server, candidate -> modes.mode(candidate.getUniqueId()) == Mode.WALL_CRAWL));
        // The subclass mock maker cannot stub JavaPlugin's final server getter.
        var serverField = JavaPlugin.class.getDeclaredField("server");
        serverField.setAccessible(true);
        serverField.set(plugin, server);
        when(server.getAllowFlight()).thenReturn(true);
        when(server.getPlayer(id)).thenReturn(player);
        when(player.getUniqueId()).thenReturn(id);
        when(player.isOnline()).thenReturn(true);
        when(player.hasPermission("spidercore.use")).thenReturn(true);
        when(player.getCurrentInput()).thenReturn(mock(Input.class));
        when(player.getVelocity()).thenReturn(new Vector());
        when(player.getLocation()).thenReturn(new Location(world, 3.65, 65, 2.5, -90, 0));
        when(server.getCurrentTick()).thenReturn(3);
        wall(4, 2, Material.STONE, FULL);
        pose(3.65, 65, 2.5, -90, 0);

        assertEquals(WallCrawlService.Toggle.ENABLED, crawl.toggle(player));
        crawl.tick(3);
        assertEquals(Mode.WALL_CRAWL, modes.mode(id));
        assertTrue(crawl.release(player));

        pose(2.95, 65, 2.5, -90, 0);
        crawl.tick(9);
        assertEquals(Mode.IDLE, modes.mode(id));
        pose(3.65, 65, 2.5, -90, 0);
        crawl.tick(12);
        assertEquals(Mode.IDLE, modes.mode(id));
        pose(2.95, 65, 2.5, -90, 0);
        crawl.tick(15);
        assertEquals(Mode.WALL_CRAWL, modes.mode(id));
    }

    private void nativeCollision() {
        when(player.wouldCollideUsing(any(BoundingBox.class))).thenAnswer(call -> {
            BoundingBox swept = call.getArgument(0);
            return solidBoxes.stream().anyMatch(swept::overlaps);
        });
    }

    private void assertSimulatedRoute(SurfaceTransitionSolver.Route route) {
        BoundingBox body = player.getBoundingBox().clone();
        for (Vec3 waypoint : route.waypoints()) {
            Vec3 current = WallCrawlSurfaceDetector.center(body);
            while (waypoint.subtract(current).length() > 1e-6) {
                Vec3 remaining = waypoint.subtract(current);
                Vec3 step = remaining.multiply(Math.min(1, .20 / remaining.length()));
                assertTrue(WallCrawlSurfaceDetector.canStep(player, body, step));
                body.shift(step.x(), step.y(), step.z());
                current = WallCrawlSurfaceDetector.center(body);
            }
        }
        assertEquals(.05, route.target().gap(body), 1e-7);
    }

    private void pose(double x, double y, double z, float yaw, float pitch) {
        when(player.getEyeLocation()).thenReturn(new Location(world, x, y + 1.62, z, yaw, pitch));
        when(player.getBoundingBox()).thenReturn(new BoundingBox(x - .3, y, z - .3, x + .3, y + 1.8, z + .3));
    }

    private void wall(int x, int z, Material type, BoundingBox shape) {
        block(x, 65, z, type, shape);
        block(x, 66, z, type, shape);
    }

    private void block(int x, int y, int z, Material type, BoundingBox shape) {
        Block block = mock(Block.class);
        BlockData data = mock(BlockData.class);
        VoxelShape geometry = mock(VoxelShape.class);
        when(block.getX()).thenReturn(x);
        when(block.getY()).thenReturn(y);
        when(block.getZ()).thenReturn(z);
        when(block.getType()).thenReturn(type);
        when(block.getCollisionShape()).thenReturn(geometry);
        when(block.getBlockData()).thenReturn(data);
        when(geometry.getBoundingBoxes()).thenReturn(List.of(shape));
        when(data.getAsString()).thenReturn(type.getKey().toString());
        when(world.getBlockAt(x, y, z)).thenReturn(block);
        solidBoxes.add(shape.clone().shift(x, y, z));
    }
}
