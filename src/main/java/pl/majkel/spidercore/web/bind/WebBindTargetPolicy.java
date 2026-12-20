package pl.majkel.spidercore.web.bind;

import org.bukkit.GameMode;
import org.bukkit.entity.Boss;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Warden;

final class WebBindTargetPolicy {
    boolean canAimAt(Player shooter, Entity candidate, WebBindConfig config) {
        if (!(candidate instanceof LivingEntity living) || living == shooter
                || shooter.getUniqueId().equals(living.getUniqueId()) || !living.isValid()
                || living.isDead() || living.isInvulnerable()
                || living.getWorld() != shooter.getWorld()) {
            return false;
        }
        if (living instanceof Player player) {
            return config.allowPlayers() && living.getWorld().getPVP() && player.isOnline()
                    && player.getGameMode() != GameMode.CREATIVE && player.getGameMode() != GameMode.SPECTATOR
                    && shooter.canSee(player);
        }
        if (living instanceof Boss || living instanceof Warden) {
            return config.allowBosses();
        }
        return living instanceof Enemy;
    }

    boolean authorize(Player shooter, LivingEntity target, WebBindConfig config) {
        if (!canAimAt(shooter, target, config)) {
            return false;
        }
        if (!(target instanceof Player player)) {
            return true;
        }
        var permission = new WebBindPlayerAuthorizationEvent(shooter, player);
        shooter.getServer().getPluginManager().callEvent(permission);
        return !permission.isCancelled() && canAimAt(shooter, player, config);
    }
}
