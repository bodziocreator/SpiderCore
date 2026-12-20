package pl.majkel.spidercore.web.bind;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebBindSessionManagerTest {
    private static final NamespacedKey AI_RESTORE_MARKER = new NamespacedKey("spidercore", "web_bind_restore_ai");
    private final World world = mock(World.class);
    private final WebBindSessionManager manager = new WebBindSessionManager(mock(Logger.class));

    WebBindSessionManagerTest() {
        when(world.getUID()).thenReturn(new UUID(0, 1));
    }

    @Test
    void locksMobAiAndRestoresOriginalStateOnEnd() {
        Player owner = owner();
        LivingEntity mob = mob(true);
        assertTrue(manager.tryBind(owner, mob, 64, config(3, 50), null));
        assertFalse(mob.hasAI());
        assertEquals((byte) 1, mob.getPersistentDataContainer().get(AI_RESTORE_MARKER, PersistentDataType.BYTE));
        var session = manager.snapshot().getFirst();
        assertEquals(owner.getUniqueId(), session.ownerId());
        assertEquals(mob.getUniqueId(), session.targetId());
        assertEquals(world.getUID(), session.worldId());
        assertEquals(64, session.startTick());
        assertEquals(164, session.expiresAt());

        assertNotNull(manager.end(mob.getUniqueId()));
        assertTrue(mob.hasAI());
        assertNull(mob.getPersistentDataContainer().get(AI_RESTORE_MARKER, PersistentDataType.BYTE));
        assertNull(manager.end(mob.getUniqueId()));
        verify(mob).setAI(false);
        verify(mob).setAI(true);
    }

    @Test
    void neverEnablesAiThatWasAlreadyDisabled() {
        LivingEntity mob = mob(false);
        assertTrue(manager.tryBind(owner(), mob, 0, config(3, 50), null));
        manager.endAll();

        assertFalse(mob.hasAI());
        assertFalse(WebBindSession.recover(mob));
        verify(mob, never()).setAI(anyBoolean());
    }

    @Test
    void leavesAiEnabledByAnotherPluginUntouched() {
        LivingEntity mob = mob(true);
        assertTrue(manager.tryBind(owner(), mob, 0, config(3, 50), null));
        mob.setAI(true);
        assertFalse(manager.snapshot().getFirst().stillRestrained());
        manager.endAll();

        assertTrue(mob.hasAI());
        assertNull(mob.getPersistentDataContainer().get(AI_RESTORE_MARKER, PersistentDataType.BYTE));
        verify(mob, times(1)).setAI(true);
    }

    @Test
    void recoveryRestoresOrphanedLockAndCanRunMoreThanOnce() {
        LivingEntity mob = mob(false);
        mob.getPersistentDataContainer().set(AI_RESTORE_MARKER, PersistentDataType.BYTE, (byte) 1);

        assertTrue(WebBindSession.recover(mob));
        assertTrue(mob.hasAI());
        assertFalse(WebBindSession.recover(mob));
        verify(mob, times(1)).setAI(true);
    }

    @Test
    void recoveryClearsOrphanedMarkerWithoutRewritingAlreadyEnabledAi() {
        LivingEntity mob = mob(true);
        mob.getPersistentDataContainer().set(AI_RESTORE_MARKER, PersistentDataType.BYTE, (byte) 1);

        assertTrue(WebBindSession.recover(mob));
        assertTrue(mob.hasAI());
        assertFalse(WebBindSession.recover(mob));
        verify(mob, never()).setAI(anyBoolean());
    }

    @Test
    void expiryHandlesTickWrapAndASecondHitCannotRefreshIt() {
        LivingEntity mob = mob(true);
        Player owner = owner();
        var config = config(3, 50);
        int start = Integer.MAX_VALUE - 20;
        assertTrue(manager.tryBind(owner, mob, start, config, null));
        assertFalse(manager.tryBind(owner(), mob, start + 35, config, null));
        var session = manager.snapshot().getFirst();
        assertFalse(session.expired(start + 99));
        assertTrue(session.expired(start + 100));
        manager.end(session.targetId());

        assertTrue(mob.hasAI());
        verify(mob, times(1)).setAI(false);
        assertTrue(manager.tryBind(owner, mob, start + 101, config, null));
    }

    @Test
    void bothLimitsReleaseCapacityWhenSessionsEnd() {
        var config = config(1, 2);
        Player first = owner();
        Player second = owner();
        Player third = owner();
        LivingEntity firstMob = mob(true);
        LivingEntity secondMob = mob(true);
        LivingEntity thirdMob = mob(true);

        assertTrue(manager.tryBind(first, firstMob, 0, config, null));
        assertFalse(manager.tryBind(first, thirdMob, 0, config, null));
        assertTrue(manager.tryBind(second, secondMob, 0, config, null));
        assertFalse(manager.tryBind(third, thirdMob, 0, config, null));
        assertTrue(thirdMob.hasAI());

        manager.endOwned(first.getUniqueId());
        assertTrue(firstMob.hasAI());
        assertFalse(secondMob.hasAI());
        assertTrue(manager.tryBind(third, thirdMob, 1, config, null));
        assertEquals(2, manager.endAll().size());
        assertTrue(secondMob.hasAI());
        assertTrue(thirdMob.hasAI());
        assertTrue(manager.snapshot().isEmpty());
    }

    @Test
    void targetCleanupWorksAfterInvalidationAndRejectsFutureBinds() {
        LivingEntity target = mob(true);
        Player owner = owner();
        assertTrue(manager.tryBind(owner, target, 0, config(3, 50), null));

        when(target.isValid()).thenReturn(false);
        manager.end(target.getUniqueId());

        assertTrue(target.hasAI());
        assertFalse(manager.tryBind(owner, target, 1, config(3, 50), null));
        assertTrue(manager.snapshot().isEmpty());
    }

    @Test
    void shutdownRestoresOtherTargetsEvenWhenOneCannotBeRestored() {
        LivingEntity first = mob(true);
        LivingEntity second = mob(true);
        Player owner = owner();
        assertTrue(manager.tryBind(owner, first, 0, config(3, 50), null));
        assertTrue(manager.tryBind(owner, second, 0, config(3, 50), null));
        doAnswer(call -> { throw new IllegalStateException("target unavailable"); }).when(first).setAI(true);

        assertEquals(2, manager.endAll().size());
        assertTrue(second.hasAI());
        assertTrue(manager.snapshot().isEmpty());
        assertEquals((byte) 1, first.getPersistentDataContainer().get(AI_RESTORE_MARKER, PersistentDataType.BYTE));
    }

    private Player owner() {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getWorld()).thenReturn(world);
        return player;
    }

    private LivingEntity mob(boolean initialAi) {
        LivingEntity mob = mock(LivingEntity.class);
        var ai = new AtomicBoolean(initialAi);
        var marker = new AtomicReference<Byte>();
        var data = mock(PersistentDataContainer.class);
        when(mob.getUniqueId()).thenReturn(UUID.randomUUID());
        when(mob.getWorld()).thenReturn(world);
        when(mob.isValid()).thenReturn(true);
        when(mob.getPersistentDataContainer()).thenReturn(data);
        when(data.get(AI_RESTORE_MARKER, PersistentDataType.BYTE)).thenAnswer(call -> marker.get());
        doAnswer(call -> {
            marker.set(call.getArgument(2));
            return null;
        }).when(data).set(eq(AI_RESTORE_MARKER), eq(PersistentDataType.BYTE), any(Byte.class));
        doAnswer(call -> {
            marker.set(null);
            return null;
        }).when(data).remove(AI_RESTORE_MARKER);
        when(mob.hasAI()).thenAnswer(call -> ai.get());
        doAnswer(call -> {
            ai.set(call.getArgument(0));
            return null;
        }).when(mob).setAI(anyBoolean());
        return mob;
    }

    private static WebBindConfig config(int perPlayer, int global) {
        return new WebBindConfig(true, 20, 100, 20, perPlayer, global, true, 2.5, false, false, true);
    }
}
