package pl.majkel.spidercore.web.zip;

import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.bukkit.util.VoxelShape;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.majkel.spidercore.config.Settings;
import pl.majkel.spidercore.movement.MovementModeManager;
import pl.majkel.spidercore.movement.MovementModeManager.Mode;
import pl.majkel.spidercore.physics.PhysicsConfig;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebAnchor;
import pl.majkel.spidercore.web.WebRayTracer;
import pl.majkel.spidercore.web.WebVisualService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;

class WebZipControllerTest {
    private final UUID id = UUID.randomUUID();
    private final UUID worldId = UUID.randomUUID();
    private final Server server = mock(Server.class);
    private final Player player = mock(Player.class);
    private final World world = mock(World.class);
    private final Block block = mock(Block.class);
    private final MovementModeManager ownership = new MovementModeManager();
    private final WebZipController controller = new WebZipController(server, Logger.getAnonymousLogger(),
            ownership, new WebRayTracer(), new WebVisualService());
    private final Settings.WebSwing rendering = new Settings.WebSwing(true, 32, new PhysicsConfig(4, 32, 1.65, 0.05),
            8, 1, 2, 0.5, 48, 384);
    private final WebZipTarget target = new WebZipTarget(
            new WebAnchor(worldId, 7, 60, 0, BlockFace.WEST, new Vec3(7, 60.9, .5), "minecraft:stone"),
            new Vec3(6.45, 60, .5));

    @BeforeEach
    void setUp() {
        when(server.getPlayer(id)).thenReturn(player);
        when(player.getUniqueId()).thenReturn(id);
        when(player.isOnline()).thenReturn(true);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.hasPermission("spidercore.use")).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(player.getEyeLocation()).thenReturn(new Location(world, .5, 61.27, .5));
        when(player.getVelocity()).thenReturn(new Vector());
        position(.5);
        when(world.getUID()).thenReturn(worldId);
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(world.getBlockAt(7, 60, 0)).thenReturn(block);
        var data = mock(BlockData.class);
        var shape = mock(VoxelShape.class);
        when(block.getType()).thenReturn(Material.STONE);
        when(block.getBlockData()).thenReturn(data);
        when(data.getAsString()).thenReturn("minecraft:stone");
        when(block.getCollisionShape()).thenReturn(shape);
        when(shape.getBoundingBoxes()).thenReturn(List.of(new BoundingBox(0, 0, 0, 1, 1, 1)));
    }

    @Test
    void switchingEitherWayClosesPreviousControllerWithoutTouchingVelocityOrFlight() {
        int[] swingClosed = {0};
        ownership.claim(id, Mode.SWINGING, playerId -> {
            assertEquals(Mode.IDLE, ownership.mode(playerId));
            swingClosed[0]++;
        });
        when(player.getVelocity()).thenReturn(new Vector(.1, -.2, .7));
        start();
        assertEquals(1, swingClosed[0]);
        assertEquals(Mode.WEB_ZIP, ownership.mode(id));
        ownership.claim(id, Mode.SWINGING, playerId -> {});
        assertEquals(0, controller.size());
        assertEquals(Mode.SWINGING, ownership.mode(id));
        controller.tick(2, true, rendering);
        verify(player, never()).setVelocity(any());
        verify(player, never()).setAllowFlight(org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    void manualReleaseAndArrivalKeepCurrentVelocity() {
        start();
        assertTrue(controller.release(player, rendering));
        assertEquals(Mode.IDLE, ownership.mode(id));

        position(6.3);
        when(player.getVelocity()).thenReturn(new Vector(.09, 0, 0));
        start();
        controller.tick(2, true, rendering);
        assertEquals(Mode.IDLE, ownership.mode(id));
        assertEquals(0, controller.size());
        verify(player, never()).setVelocity(any());
    }

    @Test
    void blockedMotionExpiresAfterConsecutiveTicksWithoutProgress() {
        start();
        for (int tick = 2; tick < 9; tick++) {
            controller.tick(tick, true, rendering);
            assertEquals(1, controller.size());
        }
        controller.tick(9, true, rendering);
        assertEquals(Mode.IDLE, ownership.mode(id));
        assertEquals(0, controller.size());
    }

    @Test
    void destroyedAnchorCancelsBeforeWritingVelocity() {
        start();
        when(block.isEmpty()).thenReturn(true);
        controller.tick(2, true, rendering);
        assertEquals(0, controller.size());
        assertEquals(Mode.IDLE, ownership.mode(id));
        verify(player, never()).setVelocity(any());
    }

    @Test
    @SuppressWarnings("deprecation")
    void postFrictionSamplesOnGroundDoNotResetAccelerationRamp() {
        when(player.isOnGround()).thenReturn(true);
        var commands = new java.util.ArrayList<Vector>();
        doAnswer(call -> {
            commands.add(call.getArgument(0));
            return null;
        }).when(player).setVelocity(any());
        double x = .5;
        start();
        for (int tick = 2; tick <= 6; tick++) {
            controller.tick(tick, true, rendering);
            Vector command = commands.getLast();
            Vector afterFriction = command.clone().multiply(.546);
            x += afterFriction.getX();
            position(x);
            when(player.getVelocity()).thenReturn(afterFriction);
        }
        assertEquals(5, commands.size());
        assertEquals(.80, commands.getLast().getX(), 1e-8);
    }

    @Test
    void repeatStartKeepsOnlyOneSessionAndDisableReleasesIt() {
        start();
        start();
        assertEquals(1, controller.size());
        controller.tick(2, false, rendering);
        assertEquals(0, controller.size());
        assertEquals(Mode.IDLE, ownership.mode(id));
    }

    @Test
    void refusesUnsafeInheritedMomentumAndAcceptsTangentialMomentum() {
        Vec3 nearby = new Vec3(2.5, 60, .5);
        assertFalse(WebZipService.canBrake(nearby, new Vec3(1.65, 0, 0), target, WebZipConfig.defaults()));
        assertTrue(WebZipService.canBrake(nearby, new Vec3(0, 0, 1.65), target, WebZipConfig.defaults()));
    }

    private void start() {
        controller.start(player, target, WebZipConfig.defaults(), rendering, 1);
    }

    private void position(double x) {
        when(player.getLocation()).thenReturn(new Location(world, x, 60, .5));
        when(player.getBoundingBox()).thenReturn(new BoundingBox(x - .3, 60, .2, x + .3, 61.5, .8));
    }
}
