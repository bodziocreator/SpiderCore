package pl.majkel.spidercore.movement;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import java.util.function.Consumer;

/** Owns movement transitions on the Paper thread. An absent lease is idle. */
public final class MovementModeManager {
    public enum Mode { IDLE, SWINGING, WEB_ZIP, WALL_CRAWL }

    private final MovementInput input = new MovementInput();

    public MovementInput input() { return input; }

    private final Map<UUID, Lease> active = new HashMap<>();

    public static boolean canControl(Player player) {
        return player.isOnline() && !player.isDead() && player.getGameMode() != GameMode.SPECTATOR
                && !player.isFlying() && !player.isGliding() && !player.isInsideVehicle()
                && !player.isRiptiding() && !player.isSwimming() && player.hasPermission("spidercore.use");
    }

    public Mode mode(UUID player) {
        Lease lease = active.get(player);
        return lease == null ? Mode.IDLE : lease.mode();
    }

    public void claim(UUID player, Mode mode, Consumer<UUID> stop) {
        if (mode == Mode.IDLE) {
            throw new IllegalArgumentException("Idle cannot own movement");
        }
        Lease previous = active.get(player);
        if (previous != null && previous.mode() != mode) {
            active.remove(player);
            previous.stop().accept(player);
        }
        input.reset(player);
        active.put(player, new Lease(mode, stop));
    }

    public void release(UUID player, Mode mode) {
        Lease lease = active.get(player);
        if (lease != null && lease.mode() == mode) {
            input.reset(player);
            active.remove(player);
        }
    }

    private record Lease(Mode mode, Consumer<UUID> stop) {}
}
