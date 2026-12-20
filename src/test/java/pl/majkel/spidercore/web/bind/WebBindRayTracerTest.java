package pl.majkel.spidercore.web.bind;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Warden;
import org.bukkit.entity.Zombie;
import org.bukkit.plugin.PluginManager;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.majkel.spidercore.physics.Vec3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebBindRayTracerTest {
    private final World world = mock(World.class);
    private final Player shooter = living(Player.class);
    private final PluginManager plugins = mock(PluginManager.class);
    private final WebBindRayTracer tracer = new WebBindRayTracer();
    private final WebBindTargetPolicy targets = new WebBindTargetPolicy();

    @BeforeEach
    void setup() {
        var server = mock(Server.class);
        when(server.getPluginManager()).thenReturn(plugins);
        when(shooter.getServer()).thenReturn(server);
        when(shooter.getEyeLocation()).thenReturn(new Location(world, 4.5, 65.62, 4.5, 0, 0));
        when(world.getUID()).thenReturn(UUID.randomUUID());
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
    }

    @Test
    void delegatesIntersectionToExactNativeHitboxesAndHitsTheNearestAllowedTarget() {
        var near = living(Zombie.class);
        var far = living(Zombie.class);
        var dead = living(Zombie.class);
        when(dead.isDead()).thenReturn(true);
        when(world.rayTraceEntities(any(Location.class), any(Vector.class), eq(20.0), eq(0.0), any()))
                .thenAnswer(call -> {
                    Predicate<Entity> filter = call.getArgument(4);
                    assertFalse(filter.test(shooter));
                    assertFalse(filter.test(dead));
                    assertTrue(filter.test(near));
                    assertTrue(filter.test(far));
                    return new RayTraceResult(new Vector(4.5, 65.62, 8.7), near);
                });
        var hit = tracer.trace(shooter, config(false, false, true)).orElseThrow();
        assertEquals(near, hit.target());
        assertEquals(8.7, hit.point().getZ());
    }

    @Test
    void blockAtSameDistanceWinsOverEntity() {
        traceTo(living(Zombie.class));
        blockedAt(8.7);
        assertTrue(tracer.trace(shooter, config(false, false, true)).isEmpty());
    }

    @Test
    void optionalWallSettingAppliesOnlyToMobs() {
        traceTo(living(Zombie.class));
        blockedAt(7);
        assertTrue(tracer.trace(shooter, config(false, false, false)).isPresent());
        traceTo(playerTarget());
        assertTrue(tracer.trace(shooter, config(true, false, false)).isEmpty());
        verify(plugins, never()).callEvent(any());
    }

    @Test
    void pvpRequiresBothWorldPvpAndAnExplicitProtectionOptIn() {
        var player = playerTarget();
        traceTo(player);
        assertTrue(tracer.trace(shooter, config(true, false, true)).isEmpty());
        doAnswer(call -> {
            WebBindPlayerAuthorizationEvent event = call.getArgument(0);
            assertTrue(event.isCancelled());
            assertEquals(shooter, event.getShooter());
            assertEquals(player, event.getTarget());
            event.setCancelled(false);
            return null;
        }).when(plugins).callEvent(any());
        assertTrue(tracer.trace(shooter, config(true, false, true)).isPresent());
        when(world.getPVP()).thenReturn(false);
        assertTrue(tracer.trace(shooter, config(true, false, true)).isEmpty());
    }

    @Test
    void protectionCallbackCannotApproveAPlayerThroughANewWall() {
        var player = playerTarget();
        traceTo(player);
        var wall = new AtomicBoolean();
        when(world.rayTraceBlocks(any(Location.class), any(Vector.class), anyDouble(), eq(FluidCollisionMode.NEVER), eq(true)))
                .thenAnswer(call -> wall.get() ? new RayTraceResult(new Vector(4.5, 65.62, 7)) : null);
        doAnswer(call -> {
            WebBindPlayerAuthorizationEvent event = call.getArgument(0);
            wall.set(true);
            event.setCancelled(false);
            return null;
        }).when(plugins).callEvent(any());

        assertTrue(tracer.trace(shooter, config(true, false, true)).isEmpty());
        verify(plugins).callEvent(any(WebBindPlayerAuthorizationEvent.class));
    }

    @Test
    void excludesPlayersDecorationPassiveMobsAndBossesByDefault() {
        var disabled = config(false, false, true);
        assertFalse(targets.canAimAt(shooter, playerTarget(), disabled));
        assertFalse(targets.canAimAt(shooter, living(ArmorStand.class), disabled));
        assertFalse(targets.canAimAt(shooter, living(Cow.class), disabled));
        var warden = living(Warden.class);
        assertFalse(targets.canAimAt(shooter, warden, disabled));
        assertTrue(targets.canAimAt(shooter, warden, config(false, true, true)));
    }

    @Test
    void doesNotCallEitherNativeRayWhenThePathIncludesAnUnloadedChunk() {
        when(world.isChunkLoaded(0, 1)).thenReturn(false);
        assertTrue(tracer.trace(shooter, config(false, false, true)).isEmpty());
        verify(world, never()).rayTraceEntities(any(Location.class), any(), anyDouble(), anyDouble(), any());
        verify(world, never()).rayTraceBlocks(any(Location.class), any(), anyDouble(), any(), eq(true));
    }

    @Test
    void pinRecordsTheExactBlockAndStopsWhenItsSurfaceChanges() {
        var target = living(Zombie.class);
        when(target.getBoundingBox()).thenReturn(new BoundingBox(4.2, 64.5, 7.7, 4.8, 66.5, 8.3));
        var block = mock(Block.class);
        var data = mock(BlockData.class);
        when(block.getX()).thenReturn(4);
        when(block.getY()).thenReturn(65);
        when(block.getZ()).thenReturn(10);
        when(block.getBlockData()).thenReturn(data);
        when(data.getAsString()).thenReturn("minecraft:stone");
        when(world.getBlockAt(4, 65, 10)).thenReturn(block);
        when(world.rayTraceBlocks(any(Location.class), eq(new Vector(0, 0, 1)), eq(2.5), eq(FluidCollisionMode.NEVER), eq(true)))
                .thenReturn(new RayTraceResult(new Vector(4.5, 65.5, 10), block, BlockFace.NORTH));
        var anchor = tracer.pin(shooter, target, config(false, false, true)).orElseThrow();
        assertEquals(new Vec3(4.5, 65.5, 10), anchor.position());
        assertTrue(tracer.isValid(world, anchor));
        when(data.getAsString()).thenReturn("minecraft:glass");
        assertFalse(tracer.isValid(world, anchor));
    }

    private void traceTo(LivingEntity target) {
        when(world.rayTraceEntities(any(Location.class), any(Vector.class), eq(20.0), eq(0.0), any()))
                .thenAnswer(call -> {
                    Predicate<Entity> filter = call.getArgument(4);
                    return filter.test(target) ? new RayTraceResult(new Vector(4.5, 65.62, 8.7), target) : null;
                });
    }

    private void blockedAt(double z) {
        when(world.rayTraceBlocks(any(Location.class), any(Vector.class), anyDouble(), eq(FluidCollisionMode.NEVER), eq(true)))
                .thenReturn(new RayTraceResult(new Vector(4.5, 65.62, z)));
    }

    private Player playerTarget() {
        Player player = living(Player.class);
        when(player.isOnline()).thenReturn(true);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.getBoundingBox()).thenReturn(new BoundingBox(4.2, 64.5, 8.7, 4.8, 66.3, 9.3));
        when(world.getPVP()).thenReturn(true);
        when(shooter.canSee(player)).thenReturn(true);
        return player;
    }

    private <T extends LivingEntity> T living(Class<T> type) {
        T entity = mock(type);
        when(entity.getUniqueId()).thenReturn(UUID.randomUUID());
        when(entity.getWorld()).thenReturn(world);
        when(entity.isValid()).thenReturn(true);
        return entity;
    }

    private WebBindConfig config(boolean players, boolean bosses, boolean lineOfSight) {
        return new WebBindConfig(true, 20, 100, 20, 3, 50, true, 2.5, players, bosses, lineOfSight);
    }
}
