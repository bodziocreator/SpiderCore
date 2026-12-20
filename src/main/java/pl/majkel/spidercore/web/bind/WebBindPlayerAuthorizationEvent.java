package pl.majkel.spidercore.web.bind;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * An explicit opt-in point for protection plugins that can authorize Web Bind in their regions.
 * The event starts cancelled; an adapter should uncancel only if its protection rules allow the shot.
 */
public final class WebBindPlayerAuthorizationEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Player shooter;
    private final Player target;
    private boolean cancelled = true;

    WebBindPlayerAuthorizationEvent(Player shooter, Player target) {
        this.shooter = shooter;
        this.target = target;
    }

    public Player getShooter() {
        return shooter;
    }

    public Player getTarget() {
        return target;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
