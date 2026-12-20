package pl.majkel.spidercore.movement;

import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SwingFlightGuardTest {
    private static final NamespacedKey CRAWL_FLAG = new NamespacedKey("spidercore", "wall_crawl_restore_flight");
    private final Server server = mock(Server.class);
    private final SwingFlightGuard guard = new SwingFlightGuard(server);

    @Test
    void blocksStartingFlightUntilTheSupportedSurvivalPlayerReleases() {
        Player player = player(UUID.randomUUID());
        guard.update(player, true);
        verify(player).setAllowFlight(true);

        var start = new PlayerToggleFlightEvent(player, true);
        guard.onFlightToggle(start);
        assertTrue(start.isCancelled());
        var stop = new PlayerToggleFlightEvent(player, false);
        guard.onFlightToggle(stop);
        assertFalse(stop.isCancelled());

        guard.update(player, false);
        verify(player).setAllowFlight(false);
        var later = new PlayerToggleFlightEvent(player, true);
        guard.onFlightToggle(later);
        assertFalse(later.isCancelled());
        verify(player, never()).setFlying(anyBoolean());
    }

    @Test
    void preservesIndependentAllowanceAndDoesNotInterceptItsToggle() {
        Player player = player(UUID.randomUUID());
        when(player.getAllowFlight()).thenReturn(true);
        guard.update(player, true);
        var event = new PlayerToggleFlightEvent(player, true);
        guard.onFlightToggle(event);
        guard.release(player);
        guard.close();

        assertFalse(event.isCancelled());
        verify(player, never()).setAllowFlight(anyBoolean());
    }

    @Test
    void sharedGuardBlocksIndependentFlightOnlyDuringWallOwnership() {
        var active = new java.util.concurrent.atomic.AtomicBoolean(true);
        var shared = new SwingFlightGuard(server, ignored -> active.get());
        Player player = player(UUID.randomUUID());
        when(player.getAllowFlight()).thenReturn(true);
        shared.update(player, true);
        var attempt = new PlayerToggleFlightEvent(player, true);
        shared.onFlightToggle(attempt);
        assertTrue(attempt.isCancelled());
        shared.release(player);
        active.set(false);
        var after = new PlayerToggleFlightEvent(player, true);
        shared.onFlightToggle(after);
        assertFalse(after.isCancelled());
        verify(player, never()).setAllowFlight(anyBoolean());
        verify(player, never()).setFlying(anyBoolean());
    }

    @Test
    void aCrawlFlightGrantIsMarkedAndRemovedWhenTheLeaseEnds() {
        var shared = new SwingFlightGuard(server, ignored -> true);
        Player player = player(UUID.randomUUID());
        var data = mock(PersistentDataContainer.class);
        when(player.getPersistentDataContainer()).thenReturn(data);
        shared.update(player, true);
        verify(data).set(CRAWL_FLAG, PersistentDataType.BYTE, (byte) 1);
        verify(player).setAllowFlight(true);
        shared.release(player);
        verify(player).setAllowFlight(false);
        verify(data).remove(CRAWL_FLAG);
    }

    @Test
    void recoversPersistedCrawlGrantAndPreservesNativeCreativeAllowance() {
        var shared = new SwingFlightGuard(server, ignored -> false);
        Player survival = player(UUID.randomUUID());
        Player creative = player(UUID.randomUUID());
        var survivalData = mock(PersistentDataContainer.class);
        var creativeData = mock(PersistentDataContainer.class);
        when(survival.getPersistentDataContainer()).thenReturn(survivalData);
        when(creative.getPersistentDataContainer()).thenReturn(creativeData);
        when(survivalData.has(CRAWL_FLAG, PersistentDataType.BYTE)).thenReturn(true);
        when(creativeData.has(CRAWL_FLAG, PersistentDataType.BYTE)).thenReturn(true);
        when(survival.getAllowFlight()).thenReturn(true);
        when(creative.getAllowFlight()).thenReturn(true);
        when(creative.getGameMode()).thenReturn(GameMode.CREATIVE);
        shared.recoverWallCrawl(survival);
        shared.recoverWallCrawl(creative);
        verify(survival).setAllowFlight(false);
        verify(creative, never()).setAllowFlight(anyBoolean());
        verify(survivalData).remove(CRAWL_FLAG);
        verify(creativeData).remove(CRAWL_FLAG);
    }

    @Test
    void doesNotLeaseOnAllowFlightTrueServerOrWithoutRopeSupport() {
        Player player = player(UUID.randomUUID());
        when(server.getAllowFlight()).thenReturn(true);
        guard.update(player, true);
        when(server.getAllowFlight()).thenReturn(false);
        guard.update(player, false);

        verify(player, never()).setAllowFlight(anyBoolean());
    }

    @Test
    void gameModeTransitionRestoresOriginalAllowanceBeforeNativeAbilitiesApply() {
        Player player = player(UUID.randomUUID());
        guard.update(player, true);
        guard.onGameModeChange(new PlayerGameModeChangeEvent(player, GameMode.CREATIVE,
                PlayerGameModeChangeEvent.Cause.PLUGIN, null));
        verify(player).setAllowFlight(false);

        when(player.getGameMode()).thenReturn(GameMode.CREATIVE);
        guard.update(player, true);
        verify(player).setAllowFlight(true);
    }

    @Test
    void oldPlayerInstanceCannotReleaseReplacementAndBothAreRestored() {
        UUID id = UUID.randomUUID();
        Player oldPlayer = player(id);
        Player replacement = player(id);
        guard.update(oldPlayer, true);
        guard.update(replacement, true);
        verify(oldPlayer).setAllowFlight(false);

        guard.release(oldPlayer);
        verify(replacement, never()).setAllowFlight(false);
        guard.release(id);
        verify(replacement).setAllowFlight(false);
    }

    @Test
    void shutdownRestoresEveryLeasedPlayerEvenWithoutServerLookup() {
        Player first = player(UUID.randomUUID());
        Player second = player(UUID.randomUUID());
        guard.update(first, true);
        guard.update(second, true);
        when(first.isOnline()).thenReturn(false);
        guard.close();

        verify(first).setAllowFlight(false);
        verify(second).setAllowFlight(false);
    }

    private static Player player(UUID id) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(id);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.isOnline()).thenReturn(true);
        return player;
    }
}
