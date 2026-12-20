package pl.majkel.spidercore.ability.agility;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.destroystokyo.paper.event.server.ServerTickStartEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Input;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import pl.majkel.spidercore.movement.MovementModeManager;
import pl.majkel.spidercore.movement.MovementModeManager.Mode;

class EnhancedAgilityServiceTest {
    private static final AgilityConfig DEFAULTS = new AgilityConfig(true, 1.10, 1.20, .75, false, .035);
    private static final AgilityConfig STEERING = new AgilityConfig(true, 1.10, 1.20, .75, true, .035);
    private static final NamespacedKey OTHER = new NamespacedKey("other_plugin", "movement");

    private final UUID id = UUID.randomUUID();
    private final Player player = mock(Player.class);
    private final Input input = mock(Input.class);
    private final TestAttribute movement = new TestAttribute();
    private final TestAttribute jump = new TestAttribute();
    private final AtomicBoolean active = new AtomicBoolean(true);
    private final AtomicReference<AgilityConfig> config = new AtomicReference<>(DEFAULTS);
    private final MovementModeManager ownership = new MovementModeManager();
    private final EnhancedAgilityService service = new EnhancedAgilityService(null, config::get,
            ignored -> active.get(), ownership, new AgilityAttributes(ignored -> movement.instance, ignored -> jump.instance));

    @BeforeEach
    void setUp() {
        when(player.getUniqueId()).thenReturn(id);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.isOnline()).thenReturn(true);
        when(player.hasGravity()).thenReturn(true);
        when(player.getCurrentInput()).thenReturn(input);
        when(player.getVelocity()).thenReturn(new Vector(.11, .38, 0));
        when(input.isForward()).thenReturn(true);
        var foreign = new AttributeModifier(OTHER, .20, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
        movement.modifiers.put(OTHER, foreign);
        jump.modifiers.put(OTHER, foreign);
    }

    @Test
    void reconcilesNativeSpeedAndJumpOnceAndPreservesForeignModifiers() {
        service.reconcile(player);
        service.reconcile(player);
        assertEquals(.10, movement.modifiers.get(AgilityAttributes.MOVEMENT_KEY).getAmount(), 1.0e-9);
        assertEquals(.20, jump.modifiers.get(AgilityAttributes.JUMP_KEY).getAmount(), 1.0e-9);
        assertEquals(AttributeModifier.Operation.MULTIPLY_SCALAR_1,
                jump.modifiers.get(AgilityAttributes.JUMP_KEY).getOperation());
        verify(movement.instance, times(1)).addTransientModifier(any());
        verify(jump.instance, times(1)).addTransientModifier(any());
        verify(movement.instance, never()).setBaseValue(org.mockito.ArgumentMatchers.anyDouble());
        verify(jump.instance, never()).setBaseValue(org.mockito.ArgumentMatchers.anyDouble());
        verify(player, never()).setVelocity(any());
        assertEquals(2, service.drainMetrics().activeModifiers());

        active.set(false);
        service.reconcile(player);
        assertForeignOnly();
        assertEquals(0, service.drainMetrics().activeModifiers());
    }

    @Test
    void reloadReplacesOnlyTheOwnedModifiers() {
        service.reconcile(player);
        config.set(new AgilityConfig(true, 1.32, 1.45, .5, false, .035));
        service.reconcile(player);
        assertEquals(.32, movement.modifiers.get(AgilityAttributes.MOVEMENT_KEY).getAmount(), 1.0e-9);
        assertEquals(.45, jump.modifiers.get(AgilityAttributes.JUMP_KEY).getAmount(), 1.0e-9);
        assertTrue(movement.modifiers.containsKey(OTHER));
        assertTrue(jump.modifiers.containsKey(OTHER));
        verify(player, never()).setVelocity(any());
    }

    @Test
    void removesOwnedModifiersOnQuitDeathAndDisable() {
        service.reconcile(player);
        service.onQuit(new PlayerQuitEvent(player, Component.empty(), PlayerQuitEvent.QuitReason.DISCONNECTED));
        assertForeignOnly();

        service.reconcile(player);
        var death = mock(PlayerDeathEvent.class);
        when(death.getEntity()).thenReturn(player);
        service.onDeath(death);
        assertForeignOnly();

        service.reconcile(player);
        service.disable();
        assertForeignOnly();
    }

    @Test
    void nativeJumpAndMovementModifiersAreSuspendedInVehicles() {
        when(player.isInsideVehicle()).thenReturn(true);
        service.reconcile(player);
        assertForeignOnly();
        verify(player, never()).setVelocity(any());
    }

    @Test
    void reducesOnlyFallDamageEvenDuringOwnedMovement() {
        ownership.claim(id, Mode.WEB_ZIP, ignored -> {});
        var fall = damage(EntityDamageEvent.DamageCause.FALL);
        service.onFallDamage(fall);
        verify(fall).setDamage(5);

        for (var cause : new EntityDamageEvent.DamageCause[]{EntityDamageEvent.DamageCause.FIRE,
                EntityDamageEvent.DamageCause.BLOCK_EXPLOSION, EntityDamageEvent.DamageCause.SUFFOCATION}) {
            var other = damage(cause);
            service.onFallDamage(other);
            verify(other, never()).setDamage(org.mockito.ArgumentMatchers.anyDouble());
        }
        when(fall.isCancelled()).thenReturn(true);
        service.onFallDamage(fall);
        when(fall.isCancelled()).thenReturn(false);
        active.set(false);
        service.onFallDamage(fall);
        verify(fall, times(1)).setDamage(org.mockito.ArgumentMatchers.anyDouble());
    }

    @Test
    void airControlLeavesVerticalVelocityAndAddsBoundedDirectionalAcceleration() {
        config.set(STEERING);
        service.reconcile(player);
        var tick = new ServerTickStartEvent(1);
        service.rememberMovementOwnership(tick);
        service.updateMovement(tick);
        verify(player).setVelocity(new Vector(.11, .38, .035));
        assertTrue(service.drainMetrics().airControlNanos() > 0);
    }

    @Test
    void defaultAirControlDoesNotWriteVelocity() {
        service.reconcile(player);
        service.updateMovement(new ServerTickStartEvent(1));
        verify(player, never()).setVelocity(any());
    }

    @ParameterizedTest
    @EnumSource(value = Mode.class, names = {"SWINGING", "WEB_ZIP", "WALL_CRAWL"})
    void ownedModesAndTheirReleaseTickSuppressVelocityAndAttributeWrites(Mode mode) {
        config.set(STEERING);
        service.reconcile(player);
        ownership.claim(id, mode, ignored -> {});
        var tick = new ServerTickStartEvent(1);
        service.rememberMovementOwnership(tick);
        assertForeignOnly();
        service.updateMovement(tick);
        ownership.release(id, mode);
        service.updateMovement(tick);
        verify(player, never()).setVelocity(any());
        assertForeignOnly();

        var next = new ServerTickStartEvent(2);
        service.rememberMovementOwnership(next);
        service.updateMovement(next);
        verify(player).setVelocity(any(Vector.class));
        assertEquals(2, service.drainMetrics().activeModifiers());
    }

    private EntityDamageEvent damage(EntityDamageEvent.DamageCause cause) {
        var event = mock(EntityDamageEvent.class);
        when(event.getEntity()).thenReturn(player);
        when(event.getCause()).thenReturn(cause);
        when(event.getDamage()).thenReturn(20.0);
        return event;
    }

    private void assertForeignOnly() {
        assertTrue(movement.modifiers.containsKey(OTHER));
        assertTrue(jump.modifiers.containsKey(OTHER));
        assertFalse(movement.modifiers.containsKey(AgilityAttributes.MOVEMENT_KEY));
        assertFalse(jump.modifiers.containsKey(AgilityAttributes.JUMP_KEY));
    }

    private static final class TestAttribute {
        final AttributeInstance instance = mock(AttributeInstance.class);
        final Map<Key, AttributeModifier> modifiers = new HashMap<>();

        TestAttribute() {
            when(instance.getModifier(any(Key.class))).thenAnswer(call -> modifiers.get(call.getArgument(0)));
            doAnswer(call -> {
                AttributeModifier modifier = call.getArgument(0);
                modifiers.put(modifier.getKey(), modifier);
                return null;
            }).when(instance).addTransientModifier(any(AttributeModifier.class));
            doAnswer(call -> {
                modifiers.remove(call.getArgument(0));
                return null;
            }).when(instance).removeModifier(any(Key.class));
        }
    }
}
