package pl.majkel.spidercore.web.zip;

import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.VoxelShape;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebRayTracer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebZipTargetTest {
    private static final BoundingBox FULL = new BoundingBox(0, 0, 0, 1, 1, 1);
    private final World world = mock(World.class);
    private final Player player = mock(Player.class);
    private final WebRayTracer tracer = new WebRayTracer();
    private final WebZipConfig config = WebZipConfig.defaults();

    @BeforeEach
    void setUp() {
        Block air = mock(Block.class);
        when(air.isEmpty()).thenReturn(true);
        when(world.getUID()).thenReturn(new UUID(0, 1));
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenReturn(air);
        when(player.getWorld()).thenReturn(world);
    }

    @Test
    void wallDestinationReservesStandingHeightEvenWhenCrouched() {
        pose(2.5, 65, 2.5, -90, 0, 1.5, 1.27);
        block(8, 66, 2, Material.STONE, FULL);

        var target = WebZipTarget.find(player, tracer, config).orElseThrow();

        assertEquals(new Vec3(-1, 0, 0), target.normal());
        assertEquals(7.45, target.destination().x(), 1e-8);
        assertEquals(65.37, target.destination().y(), 1e-8);
        var box = ArgumentCaptor.forClass(BoundingBox.class);
        verify(player).wouldCollideUsing(box.capture());
        assertEquals(1.8, box.getValue().getHeight(), 1e-8);
        assertEquals(7.75, box.getValue().getMaxX(), 1e-8);
    }

    @Test
    void floorSlabUsesItsActualTopAndKeepsFeetAboveIt() {
        pose(2.5, 70, 2.5, 0, 90, 1.8, 1.62);
        block(2, 65, 2, Material.OAK_SLAB, new BoundingBox(0, 0, 0, 1, .5, 1));

        var target = WebZipTarget.find(player, tracer, config).orElseThrow();

        assertEquals(BlockFace.UP, target.anchor().face());
        assertEquals(65.5, target.anchor().position().y(), 1e-8);
        assertEquals(65.75, target.destination().y(), 1e-8);
    }

    @Test
    void dividedStairShapeUsesTheSideOfTheStepTheReticleActuallyHits() {
        pose(2.5, 65, 2.5, -90, 0, 1.8, 1.62);
        block(8, 66, 2, Material.OAK_STAIRS, new BoundingBox(0, 0, 0, 1, .5, 1),
                new BoundingBox(.5, .5, 0, 1, 1, 1));

        var target = WebZipTarget.find(player, tracer, config).orElseThrow();

        assertEquals(8.5, target.anchor().position().x(), 1e-8);
        assertEquals(7.95, target.destination().x(), 1e-8);
        assertTrue(target.isValid(player, tracer));
    }

    @Test
    void ceilingDestinationKeepsThePlayersHeadBelowTheSurface() {
        pose(2.5, 65, 2.5, 0, -90, 1.8, 1.62);
        block(2, 73, 2, Material.STONE, FULL);

        var target = WebZipTarget.find(player, tracer, config).orElseThrow();

        assertEquals(BlockFace.DOWN, target.anchor().face());
        assertEquals(70.95, target.destination().y(), 1e-8);
    }

    @Test
    void triesFartherOutAlongTheSameNormalBeforeFailing() {
        pose(2.5, 65, 2.5, -90, 0, 1.8, 1.62);
        block(8, 66, 2, Material.STONE, FULL);
        when(player.wouldCollideUsing(any(BoundingBox.class)))
                .thenAnswer(call -> call.<BoundingBox>getArgument(0).getMaxX() > 7.61);

        var target = WebZipTarget.find(player, tracer, config).orElseThrow();

        assertEquals(7.2, target.destination().x(), 1e-8);
        when(player.wouldCollideUsing(any(BoundingBox.class))).thenReturn(true);
        assertTrue(WebZipTarget.find(player, tracer, config).isEmpty());
    }

    @Test
    void invalidatesRemovedCollisionFaceEvenIfReportedBlockStateIsUnchanged() {
        pose(2.5, 65, 2.5, -90, 0, 1.8, 1.62);
        VoxelShape face = block(8, 66, 2, Material.STONE, FULL);
        var target = WebZipTarget.find(player, tracer, config).orElseThrow();
        assertTrue(target.isValid(player, tracer));

        when(face.getBoundingBoxes()).thenReturn(List.of(new BoundingBox(.25, 0, 0, 1, 1, 1)));
        assertFalse(target.isValid(player, tracer));
    }

    @Test
    void stopsIfANewNeighborIntersectsThePreviouslySafeDestination() {
        pose(2.5, 65, 2.5, -90, 0, 1.8, 1.62);
        block(8, 66, 2, Material.STONE, FULL);
        var target = WebZipTarget.find(player, tracer, config).orElseThrow();
        BoundingBox neighbor = new BoundingBox(7, 67, 2.6, 8, 68, 3);

        when(player.wouldCollideUsing(any(BoundingBox.class)))
                .thenAnswer(call -> call.<BoundingBox>getArgument(0).overlaps(neighbor));

        assertFalse(target.isValid(player, tracer));
    }

    @Test
    void rejectsNearAnchorsWithoutCheckingOccupancy() {
        pose(2.5, 65, 2.5, -90, 0, 1.8, 1.62);
        block(6, 66, 2, Material.STONE, FULL);

        assertTrue(WebZipTarget.find(player, tracer, config).isEmpty());
        verify(player, never()).wouldCollideUsing(any(BoundingBox.class));
    }

    @Test
    void rejectsMovementIntoAnUnloadedNeighbor() {
        pose(13.5, 65, 2.5, -90, 0, 1.8, 1.62);
        when(world.isChunkLoaded(1, 0)).thenReturn(false);

        assertTrue(WebZipTarget.pathChunksLoaded(player, new Vec3(.5, 0, 0)));
        assertFalse(WebZipTarget.pathChunksLoaded(player, new Vec3(1.5, 0, 0)));
    }

    private void pose(double x, double y, double z, float yaw, float pitch, double height, double eyeHeight) {
        when(player.getLocation()).thenReturn(new Location(world, x, y, z));
        when(player.getEyeLocation()).thenReturn(new Location(world, x, y + eyeHeight, z, yaw, pitch));
        when(player.getBoundingBox()).thenReturn(new BoundingBox(x - .3, y, z - .3, x + .3, y + height, z + .3));
    }

    private VoxelShape block(int x, int y, int z, Material type, BoundingBox... boxes) {
        Block block = mock(Block.class);
        BlockData data = mock(BlockData.class);
        VoxelShape shape = mock(VoxelShape.class);
        when(block.getX()).thenReturn(x);
        when(block.getY()).thenReturn(y);
        when(block.getZ()).thenReturn(z);
        when(block.getType()).thenReturn(type);
        when(block.getCollisionShape()).thenReturn(shape);
        when(block.getBlockData()).thenReturn(data);
        when(data.getAsString()).thenReturn("minecraft:" + type.name());
        when(shape.getBoundingBoxes()).thenReturn(List.of(boxes));
        when(world.getBlockAt(x, y, z)).thenReturn(block);
        return shape;
    }
}
