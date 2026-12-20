package pl.majkel.spidercore.web.zip;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import pl.majkel.spidercore.web.WebAnchor;

/** Allows region integrations to deny use at the remote anchor and the destination. */
public final class WebZipStartEvent extends PlayerEvent implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final WebZipTarget target;
    private boolean cancelled;

    WebZipStartEvent(Player player, WebZipTarget target) {
        super(player);
        this.target = target;
    }

    public WebAnchor getAnchor() {
        return target.anchor();
    }

    public WebZipTarget getTarget() {
        return target;
    }

    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancelled) { this.cancelled = cancelled; }
    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
