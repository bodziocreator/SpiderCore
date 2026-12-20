package pl.majkel.spidercore.movement.crawl;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import pl.majkel.spidercore.movement.MovementModeManager;
import pl.majkel.spidercore.movement.MovementModeManager.Mode;
import pl.majkel.spidercore.physics.Vec3;
import pl.majkel.spidercore.web.WebAnchor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WallCrawlSessionTest {
    private static final NamespacedKey FLAG = new NamespacedKey("spidercore", "wall_crawl_restore_gravity");
    private final Player player = mock(Player.class);
    private final PersistentDataContainer data = mock(PersistentDataContainer.class);
    private final AtomicBoolean gravity = new AtomicBoolean(true);
    private final AtomicBoolean marker = new AtomicBoolean(false);
    private final WallCrawlSurface surface = new WallCrawlSurface(
            new WebAnchor(UUID.randomUUID(), 0, 60, 2, BlockFace.NORTH, new Vec3(.5, 60.5, 2), "minecraft:stone"), .05);

    @BeforeEach
    void setUp() {
        when(player.getPersistentDataContainer()).thenReturn(data);
        when(player.getCurrentInput()).thenReturn(mock(Input.class));
        when(player.getVelocity()).thenReturn(new Vector(.11, .13, 0));
        when(player.getLocation()).thenReturn(new Location(null, .5, 60, 1));
        when(player.hasGravity()).thenAnswer(call -> gravity.get());
        when(data.has(FLAG, PersistentDataType.BYTE)).thenAnswer(call -> marker.get());
        doAnswer(call -> {
            marker.set(true);
            return null;
        }).when(data).set(eq(FLAG), eq(PersistentDataType.BYTE), eq((byte) 1));
        doAnswer(call -> {
            marker.set(false);
            return null;
        }).when(data).remove(FLAG);
        doAnswer(call -> {
            gravity.set(call.getArgument(0));
            return null;
        }).when(player).setGravity(anyBoolean());
    }

    @Test
    void restoresOwnedGravityAndDoesNotRewriteMomentum() {
        var session = new WallCrawlSession(player, surface, 1);
        session.attach();
        assertTrue(session.previousGravity);
        assertFalse(gravity.get());
        assertTrue(marker.get());
        session.close();
        session.close();
        assertTrue(gravity.get());
        assertFalse(marker.get());
        verify(player, never()).setVelocity(any());
    }

    @Test
    void leavesPreexistingDisabledGravityAlone() {
        gravity.set(false);
        var session = new WallCrawlSession(player, surface, 1);
        session.attach();
        session.close();
        assertFalse(session.previousGravity);
        assertFalse(gravity.get());
        assertFalse(marker.get());
        verify(player, never()).setGravity(anyBoolean());
    }

    @Test
    void removesRecoveryMarkerWhenAnotherPluginAlreadyRestoredGravity() {
        var session = new WallCrawlSession(player, surface, 1);
        session.attach();
        gravity.set(true);
        session.close();
        assertFalse(marker.get());
        verify(player, never()).setGravity(true);
    }

    @Test
    void restoresPersistedGravityLeaseOnJoin() {
        marker.set(true);
        gravity.set(false);
        WallCrawlSession.recover(player);
        assertTrue(gravity.get());
        assertFalse(marker.get());
    }

    @Test
    void estimatesOnlyTheVanillaStrafeAlongTheWall() {
        Vec3 north = new Vec3(0, 0, -1);
        var diagonal = new WallCrawlPhysics.Input(true, false, false, true, false, false);
        Vec3 residual = WallCrawlService.vanillaAirStrafe(diagonal, north, 0, false);
        assertEquals(-.02 / Math.sqrt(2), residual.x(), 1e-10);
        assertEquals(0, residual.y(), 1e-10);
        assertEquals(0, residual.dot(north), 1e-10);
    }

    @ParameterizedTest
    @EnumSource(value = Mode.class, names = {"SWINGING", "WEB_ZIP"})
    void relinquishesGravityBeforeNextMovementModeClaimsVelocity(Mode next) {
        var session = new WallCrawlSession(player, surface, 1);
        var manager = new MovementModeManager();
        var id = UUID.randomUUID();
        manager.claim(id, Mode.WALL_CRAWL, stopped -> {
            assertEquals(Mode.IDLE, manager.mode(stopped));
            session.close();
        });
        session.attach();
        manager.claim(id, next, ignored -> {});
        assertEquals(next, manager.mode(id));
        assertTrue(gravity.get());
        verify(player, never()).setVelocity(any());
    }
}
