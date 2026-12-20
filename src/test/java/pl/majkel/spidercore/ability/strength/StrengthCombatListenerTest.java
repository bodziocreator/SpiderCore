package pl.majkel.spidercore.ability.strength;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.papermc.paper.event.entity.EntityKnockbackEvent.Cause;
import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.World;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityDamageEvent.DamageModifier;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class StrengthCombatListenerTest {
    private static final double EPSILON = 1e-8;
    private final Player attacker = mock(Player.class);
    private final LivingEntity mob = mock(LivingEntity.class);
    private final World world = mock(World.class);
    private final AtomicBoolean active = new AtomicBoolean(true);
    private final AtomicBoolean pvp = new AtomicBoolean();
    private final AtomicInteger tick = new AtomicInteger(100);
    private final StrengthCombatListener listener = new StrengthCombatListener(
            () -> new StrengthConfig(true, 1.25, 1.15), pvp::get, player -> active.get(), tick::get);

    @BeforeEach
    void setUp() {
        when(attacker.getUniqueId()).thenReturn(UUID.randomUUID());
        when(attacker.getWorld()).thenReturn(world);
        when(mob.getUniqueId()).thenReturn(UUID.randomUUID());
        when(mob.getVelocity()).thenReturn(new Vector());
    }

    @Test
    void amplifiesBaseDamageAtMostOnceWhileKeepingTheExistingDamageCause() {
        var attack = direct(mob);
        listener.onMeleeDamage(attack);
        listener.onMeleeDamage(attack);

        assertEquals(5, attack.getDamage(), EPSILON);
        assertEquals(DamageCause.ENTITY_ATTACK, attack.getCause());
        assertFalse(attack.isCancelled());
    }

    @Test
    void ignoresArrowsEvenWhenCausedByAnActivePlayer() {
        var arrow = mock(Arrow.class);
        var damage = damage(arrow, mob, DamageCause.PROJECTILE, arrow);
        listener.onMeleeDamage(damage);
        listener.observeMeleeDamage(damage);
        var knockback = push(mob, Cause.ENTITY_ATTACK, new Vector(.4, .2, 0));
        listener.onKnockback(knockback);

        assertEquals(4, damage.getDamage(), EPSILON);
        assertEquals(new Vector(.4, .2, 0), knockback.getKnockback());
    }

    @Test
    void ignoresAnIndirectSourceEvenIfItWasAssignedTheMeleeCause() {
        var damage = damage(attacker, mob, DamageCause.ENTITY_ATTACK, mock(Arrow.class));
        listener.onMeleeDamage(damage);
        assertEquals(4, damage.getDamage(), EPSILON);
    }

    @Test
    void ignoresNonMeleeDamageAndAnInactivePlayer() {
        var environmental = damage(attacker, mob, DamageCause.FALL, attacker);
        listener.onMeleeDamage(environmental);
        assertEquals(4, environmental.getDamage(), EPSILON);

        active.set(false);
        var disabled = direct(mob);
        listener.onMeleeDamage(disabled);
        assertEquals(4, disabled.getDamage(), EPSILON);
    }

    @Test
    void keepsCancellationAndDoesNotAuthorizeItsKnockback() {
        var damage = direct(mob);
        damage.setCancelled(true);
        listener.onMeleeDamage(damage);
        listener.observeMeleeDamage(damage);
        var knockback = push(mob, Cause.ENTITY_ATTACK, new Vector(.4, .2, 0));
        listener.onKnockback(knockback);

        assertTrue(damage.isCancelled());
        assertEquals(4, damage.getDamage(), EPSILON);
        assertEquals(.4, knockback.getKnockback().getX(), EPSILON);
    }

    @Test
    void scalesTheAuthorizedPlanarImpulseWithoutScalingExistingMomentumOrVerticalMotion() {
        when(mob.getVelocity()).thenReturn(new Vector(.2, -.15, 0));
        listener.observeMeleeDamage(direct(mob));
        var knockback = push(mob, Cause.ENTITY_ATTACK, new Vector(.3, .2, 0));
        listener.onKnockback(knockback);
        listener.onKnockback(knockback);

        assertEquals(.36, knockback.getKnockback().getX(), EPSILON);
        assertEquals(.2, knockback.getKnockback().getY(), EPSILON);
        assertEquals(0, knockback.getKnockback().getZ(), EPSILON);
        assertEquals(new Vector(.2, -.15, 0), mob.getVelocity());
    }

    @Test
    void usesTheResistanceAdjustedImpulseAndDoesNotBypassFullResistance() {
        when(mob.getVelocity()).thenReturn(new Vector(.2, 0, 0));
        listener.observeMeleeDamage(direct(mob));
        var partial = push(mob, Cause.ENTITY_ATTACK, new Vector(.1, .2, 0));
        var fullyResisted = push(mob, Cause.ENTITY_ATTACK, new Vector(-.1, 0, 0));
        listener.onKnockback(partial);
        listener.onKnockback(fullyResisted);

        assertEquals(.13, partial.getKnockback().getX(), EPSILON);
        assertEquals(new Vector(-.1, 0, 0), fullyResisted.getKnockback());
    }

    @Test
    void requiresAnUncancelledAttackFromTheSameTickForTheSameTarget() {
        var orphaned = push(mob, Cause.ENTITY_ATTACK, new Vector(.4, .2, 0));
        listener.onKnockback(orphaned);
        var damage = direct(mob);
        listener.observeMeleeDamage(damage);
        damage.setCancelled(true);
        var lateCancellation = push(mob, Cause.ENTITY_ATTACK, new Vector(.4, .2, 0));
        listener.onKnockback(lateCancellation);
        listener.observeMeleeDamage(direct(mob));
        tick.incrementAndGet();
        var stale = push(mob, Cause.ENTITY_ATTACK, new Vector(.4, .2, 0));
        listener.onKnockback(stale);

        assertEquals(.4, orphaned.getKnockback().getX(), EPSILON);
        assertEquals(.4, lateCancellation.getKnockback().getX(), EPSILON);
        assertEquals(.4, stale.getKnockback().getX(), EPSILON);
    }

    @Test
    void ignoresCancelledExplosionSweepAndUnrelatedTargetKnockbacks() {
        listener.observeMeleeDamage(direct(mob));
        LivingEntity unrelated = mock(LivingEntity.class);
        when(unrelated.getUniqueId()).thenReturn(UUID.randomUUID());
        var cancelled = push(mob, Cause.ENTITY_ATTACK, new Vector(.4, .2, 0));
        cancelled.setCancelled(true);
        for (var event : new EntityPushedByEntityAttackEvent[]{cancelled,
                push(mob, Cause.EXPLOSION, new Vector(.4, .2, 0)),
                push(mob, Cause.SWEEP_ATTACK, new Vector(.4, .2, 0)),
                push(unrelated, Cause.ENTITY_ATTACK, new Vector(.4, .2, 0))}) {
            listener.onKnockback(event);
            assertEquals(.4, event.getKnockback().getX(), EPSILON);
        }
        assertTrue(cancelled.isCancelled());
    }

    @Test
    void leavesPvpDamageAndKnockbackAloneUnlessExplicitlyEnabledInTheWorld() {
        var defender = mock(Player.class);
        when(defender.getUniqueId()).thenReturn(UUID.randomUUID());
        when(defender.getWorld()).thenReturn(world);
        when(defender.getVelocity()).thenReturn(new Vector());
        when(world.getPVP()).thenReturn(true);
        var unapprovedAttack = direct(defender);
        listener.onMeleeDamage(unapprovedAttack);
        listener.observeMeleeDamage(unapprovedAttack);
        var unapprovedPush = push(defender, Cause.ENTITY_ATTACK, new Vector(.4, .2, 0));
        listener.onKnockback(unapprovedPush);
        assertEquals(4, unapprovedAttack.getDamage(), EPSILON);
        assertEquals(.4, unapprovedPush.getKnockback().getX(), EPSILON);

        pvp.set(true);
        when(world.getPVP()).thenReturn(false);
        var worldDenied = direct(defender);
        listener.onMeleeDamage(worldDenied);
        assertEquals(4, worldDenied.getDamage(), EPSILON);

        when(world.getPVP()).thenReturn(true);
        var authorizedAttack = direct(defender);
        listener.onMeleeDamage(authorizedAttack);
        listener.observeMeleeDamage(authorizedAttack);
        var authorizedPush = push(defender, Cause.ENTITY_ATTACK, new Vector(.4, .2, 0));
        listener.onKnockback(authorizedPush);
        assertEquals(5, authorizedAttack.getDamage(), EPSILON);
        assertEquals(.46, authorizedPush.getKnockback().getX(), EPSILON);
    }

    private EntityDamageByEntityEvent direct(Entity victim) {
        return damage(attacker, victim, DamageCause.ENTITY_ATTACK, attacker);
    }

    private EntityDamageByEntityEvent damage(Entity damager, Entity victim, DamageCause cause, Entity direct) {
        DamageSource source = mock(DamageSource.class);
        when(source.getDirectEntity()).thenReturn(direct);
        when(source.getCausingEntity()).thenReturn(attacker);
        var modifiers = new EnumMap<DamageModifier, Double>(DamageModifier.class);
        modifiers.put(DamageModifier.BASE, 4.0);
        return new EntityDamageByEntityEvent(damager, victim, cause, source, modifiers,
                Map.of(DamageModifier.BASE, amount -> -0.0), false);
    }

    private EntityPushedByEntityAttackEvent push(Entity target, Cause cause, Vector delta) {
        return new EntityPushedByEntityAttackEvent(target, cause, attacker, delta);
    }
}
