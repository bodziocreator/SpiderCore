package pl.majkel.spidercore.web;

import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.VoxelShape;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.majkel.spidercore.physics.Vec3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.intThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebRayTracerTest {
    private static final BoundingBox FULL = new BoundingBox(0, 0, 0, 1, 1, 1);
    private final UUID worldId = UUID.randomUUID();
    private final WebRayTracer tracer = new WebRayTracer();
    private final World world = mock(World.class);
    private final Block air = mock(Block.class);

    @BeforeEach
    void setUpWorld() {
        when(world.getUID()).thenReturn(worldId);
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenReturn(air);
        when(air.isEmpty()).thenReturn(true);
    }

    @Test
    void findsTheClosestSurfaceFromEyeDirectionAndUsesItsActualCoordinates() {
        block(5, 65, 2, Material.OAK_SLAB, "minecraft:oak_slab[type=bottom]",
                new BoundingBox(0, 0, 0, 1, .5, 1));
        block(8, 65, 2, Material.STONE, "minecraft:stone", FULL);

        WebAnchor anchor = tracer.trace(eye(2.5, 65.2, 2.5), 32).orElseThrow();

        assertEquals(worldId, anchor.worldId());
        assertEquals(5, anchor.blockX());
        assertEquals(65, anchor.blockY());
        assertEquals(2, anchor.blockZ());
        assertEquals(BlockFace.WEST, anchor.face());
        assertEquals(5.0, anchor.position().x(), 1e-9);
        assertEquals(65.2, anchor.position().y(), 1e-9);
        assertEquals(2.5, anchor.position().z(), 1e-9);
        assertEquals("minecraft:oak_slab[type=bottom]", anchor.blockState());
    }

    @Test
    void passesAboveBottomSlabAndThroughFluidsAndNonCollidingBlocks() {
        block(3, 65, 2, Material.WATER, "minecraft:water[level=0]", FULL);
        block(4, 65, 2, Material.TORCH, "minecraft:torch");
        block(5, 65, 2, Material.OAK_SLAB, "minecraft:oak_slab[type=bottom]",
                new BoundingBox(0, 0, 0, 1, .5, 1));
        block(8, 65, 2, Material.STONE, "minecraft:stone", FULL);

        var anchor = tracer.trace(eye(2.5, 65.9, 2.5), 32).orElseThrow();
        assertEquals(8, anchor.blockX());
        assertTrue(tracer.trace(eye(2.5, 65.9, 2.5), 5.49).isEmpty());
        assertTrue(tracer.trace(eye(2.5, 65.9, 2.5), 5.5).isPresent());
    }

    @Test
    void hitsFenceAboveItsOwnBlockWithoutAnchoringToAir() {
        block(5, 64, 2, Material.OAK_FENCE, "minecraft:oak_fence",
                new BoundingBox(.375, 0, .375, .625, 1.5, .625));

        var anchor = tracer.trace(eye(2.5, 65.25, 2.5), 32).orElseThrow();
        assertEquals(64, anchor.blockY());
        assertEquals(5.375, anchor.position().x(), 1e-9);
        assertEquals(65.25, anchor.position().y(), 1e-9);
    }

    @Test
    void neverReadsBlocksInUnloadedPathAndAvoidsUnsafeGeometryLookupAtChunkBorder() {
        Block boundary = block(15, 65, 2, Material.STONE, "minecraft:stone", FULL);
        when(world.isChunkLoaded(1, 0)).thenReturn(false);

        assertTrue(tracer.trace(eye(14.5, 65.2, 2.5), 32).isEmpty());
        assertTrue(tracer.trace(eye(14.5, 66.2, 2.5), 32).isEmpty());
        verify(boundary, never()).getCollisionShape();
        verify(world, never()).getBlockAt(intThat(x -> x >= 16), anyInt(), anyInt());
    }

    @Test
    void rejectsWorldChunkAndShapeStateChanges() {
        Block block = block(5, 65, 2, Material.OAK_SLAB, "minecraft:oak_slab[type=bottom]",
                new BoundingBox(0, 0, 0, 1, .5, 1));
        var anchor = tracer.trace(eye(2.5, 65.2, 2.5), 32).orElseThrow();
        assertTrue(tracer.isValid(world, anchor));

        when(block.getBlockData().getAsString()).thenReturn("minecraft:oak_slab[type=top]");
        assertFalse(tracer.isValid(world, anchor));
        when(world.isChunkLoaded(0, 0)).thenReturn(false);
        assertFalse(tracer.isValid(world, anchor));
        when(world.getUID()).thenReturn(UUID.randomUUID());
        assertFalse(tracer.isValid(world, anchor));
    }

    @Test
    void supportsNegativeChunksAndDoesNotUseAnInvalidAnchor() {
        block(-5, 65, 2, Material.WHITE_SHULKER_BOX, "minecraft:white_shulker_box", FULL);
        block(-3, 65, 2, Material.STONE, "minecraft:stone", FULL);
        assertTrue(tracer.trace(eye(-8.5, 65.2, 2.5), 32).isEmpty());
        var anchor = tracer.trace(eye(-3.5, 65.2, 2.5), 32).orElseThrow();
        assertEquals(-1, anchor.chunkX());
        assertEquals(new Vec3(-3, 65.2, 2.5), anchor.position());
    }

    private Location eye(double x, double y, double z) {
        return new Location(world, x, y, z, -90, 0);
    }

    private Block block(int x, int y, int z, Material type, String state, BoundingBox... boxes) {
        Block block = mock(Block.class);
        BlockData data = mock(BlockData.class);
        VoxelShape shape = mock(VoxelShape.class);
        when(block.getX()).thenReturn(x);
        when(block.getY()).thenReturn(y);
        when(block.getZ()).thenReturn(z);
        when(block.getType()).thenReturn(type);
        when(block.getCollisionShape()).thenReturn(shape);
        when(shape.getBoundingBoxes()).thenReturn(List.of(boxes));
        when(block.getBlockData()).thenReturn(data);
        when(data.getAsString()).thenReturn(state);
        when(world.getBlockAt(x, y, z)).thenReturn(block);
        return block;
    }
}
