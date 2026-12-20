package pl.majkel.spidercore.web;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.majkel.spidercore.physics.Vec3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WebVisualServiceTest {
    private static final UUID WORLD_ID = new UUID(0, 1);
    private static final WebAnchor ANCHOR = new WebAnchor(WORLD_ID, 4, 63, 0,
            BlockFace.WEST, new Vec3(4, 63.65, 0), "minecraft:stone");

    private final World world = mock(World.class);
    private final WebVisualService visuals = new WebVisualService();

    @BeforeEach
    void setWorldId() {
        when(world.getUID()).thenReturn(WORLD_ID);
    }

    @Test
    void respectsSharedBudgetAcrossEffectsAndPlayersUntilNextTick() {
        Player first = player(2);
        Player second = player(3);

        assertEquals(0, visuals.rope(first, ANCHOR, 0.5, 6));
        visuals.beginTick(8);
        assertEquals(6, visuals.shot(first, ANCHOR, 0.5, 6));
        assertEquals(0, visuals.release(first, ANCHOR, 6));
        assertEquals(2, visuals.rope(second, ANCHOR, 0.5, 6));
        assertEquals(0, visuals.release(second, ANCHOR, 6));
        verify(world).spawnParticle(eq(Particle.DUST), anyDouble(), anyDouble(), anyDouble(), eq(4),
                anyDouble(), anyDouble(), anyDouble(), anyDouble(), isA(Particle.DustOptions.class), eq(false));
        verify(world, times(4)).spawnParticle(eq(Particle.DUST), anyDouble(), anyDouble(), anyDouble(), eq(1),
                isA(Particle.DustOptions.class));

        visuals.beginTick(8);
        assertEquals(4, visuals.release(first, ANCHOR, 6));
        assertEquals(2, visuals.rope(first, ANCHOR, 0.5, 6));
        assertEquals(2, visuals.release(second, ANCHOR, 6));
    }

    @Test
    void constrainsRopeDensityAndRejectsCrossWorldOrInvalidSpacing() {
        Player player = player(2);
        visuals.beginTick(20);
        var foreign = new WebAnchor(new UUID(0, 4), 4, 63, 0, BlockFace.WEST, ANCHOR.position(), "minecraft:stone");

        assertEquals(0, visuals.rope(player, foreign, 0.5, 20));
        assertEquals(0, visuals.shot(player, foreign, 0.5, 20));
        assertEquals(0, visuals.release(player, foreign, 20));
        assertEquals(0, visuals.rope(player, ANCHOR, Double.NaN, 20));
        assertEquals(4, visuals.rope(player, ANCHOR, 1.0, 20));
        verify(world, times(4)).spawnParticle(eq(Particle.DUST), anyDouble(), anyDouble(), anyDouble(), eq(1),
                isA(Particle.DustOptions.class));
    }

    @Test
    void reopeningTickForZipDoesNotResetTheBudgetSpentBySwing() {
        Player first = player(2);
        Player second = player(3);
        when(first.getWorld()).thenReturn(world);
        visuals.openTick(7, 5);
        assertEquals(4, visuals.arrival(first, ANCHOR, 4));
        visuals.openTick(7, 5);
        assertEquals(0, visuals.rope(first, ANCHOR, 0.5, 4));
        assertEquals(1, visuals.rope(second, ANCHOR, 0.5, 4));
        visuals.openTick(8, 5);
        assertEquals(4, visuals.arrival(first, ANCHOR, 4));
    }

    @Test
    void failedEmissionDoesNotRestorePotentiallySpentBudget() {
        Player first = player(2);
        Player second = player(3);
        visuals.beginTick(1);
        doThrow(new IllegalStateException("particle emission failed")).when(world)
                .spawnParticle(eq(Particle.DUST), anyDouble(), anyDouble(), anyDouble(), anyInt(),
                        isA(Particle.DustOptions.class));

        assertThrows(IllegalStateException.class, () -> visuals.rope(first, ANCHOR, 0.5, 10));
        assertEquals(0, visuals.release(second, ANCHOR, 10));
        verifyNoInteractions(second);
    }

    private Player player(long suffix) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(new UUID(0, suffix));
        when(player.getEyeLocation()).thenReturn(new Location(world, 0, 64, 0));
        return player;
    }
}
