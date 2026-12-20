package pl.majkel.spidercore.web.bind;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.majkel.spidercore.physics.Vec3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.doubleThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WebBindVisualServiceTest {
    private static final UUID WORLD_ID = new UUID(0, 1);
    private final World world = mock(World.class);
    private final LivingEntity target = mock(LivingEntity.class);
    private final Player shooter = mock(Player.class);
    private final WebBindVisualService visuals = new WebBindVisualService();

    @BeforeEach
    void setGeometry() {
        when(world.getUID()).thenReturn(WORLD_ID);
        when(target.getWorld()).thenReturn(world);
        when(target.getBoundingBox()).thenReturn(new BoundingBox(-0.3, 64, -0.3, 0.3, 65.8, 0.3));
        when(shooter.getEyeLocation()).thenReturn(new Location(world, 0, 65.6, -8));
    }

    @Test
    void shotAndRenderAndReleaseShareTheExactSameBudget() {
        assertEquals(0, visuals.render(target, null));
        visuals.beginTick(12);
        assertEquals(12, visuals.shot(shooter, target, new Vector(0, 65, -0.3)));
        assertEquals(0, visuals.render(target, null));
        assertEquals(0, visuals.release(target));
        verify(world).spawnParticle(eq(Particle.DUST), eq(0d), eq(65d), eq(-0.3d), eq(5),
                eq(0.09d), eq(0.09d), eq(0.09d), eq(0d), isA(Particle.DustOptions.class), eq(false));
        verify(world, times(7)).spawnParticle(eq(Particle.DUST), anyDouble(), anyDouble(), anyDouble(),
                eq(1), isA(Particle.DustOptions.class));

        visuals.beginTick(11);
        assertEquals(7, visuals.release(target));
        assertEquals(4, visuals.render(target, null));
    }

    @Test
    void rendersTwoWrapsAndAddsLashingsOnlyInTheAnchorWorld() {
        var foreignPin = pin(new UUID(0, 2));
        visuals.beginTick(60);
        assertEquals(20, visuals.render(target, foreignPin));

        visuals.beginTick(60);
        assertEquals(30, visuals.render(target, pin(WORLD_ID)));
        verify(world, times(2)).spawnParticle(eq(Particle.DUST),
                doubleThat(x -> Math.abs(x - (2 - 0.035)) < 1.0e-9),
                doubleThat(y -> Math.abs(y - 64.9) < 1.0e-9), eq(0d),
                eq(1), isA(Particle.DustOptions.class));
    }

    @Test
    void refusesVisualShotsAcrossWorlds() {
        when(shooter.getEyeLocation()).thenReturn(new Location(mock(World.class), 0, 65.6, -8));
        visuals.beginTick(24);
        assertEquals(0, visuals.shot(shooter, target, new Vector(0, 65, -0.3)));
        verifyNoInteractions(world);
    }

    @Test
    void failedEmissionCannotSpendTheSameBudgetTwice() {
        visuals.beginTick(1);
        doThrow(new IllegalStateException("particles unavailable")).when(world)
                .spawnParticle(eq(Particle.DUST), anyDouble(), anyDouble(), anyDouble(),
                        eq(1), isA(Particle.DustOptions.class));
        assertThrows(IllegalStateException.class, () -> visuals.render(target, null));
        assertEquals(0, visuals.release(target));
    }

    private static WebPinAnchor pin(UUID worldId) {
        return new WebPinAnchor(worldId, 2, 64, 0, BlockFace.WEST, new Vec3(2, 64.9, 0), "minecraft:stone");
    }
}
