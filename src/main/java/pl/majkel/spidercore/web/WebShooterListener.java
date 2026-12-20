package pl.majkel.spidercore.web;

import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import pl.majkel.spidercore.item.ItemIdentityService;
import pl.majkel.spidercore.movement.SwingController;
import pl.majkel.spidercore.movement.crawl.WallCrawlService;
import pl.majkel.spidercore.web.bind.WebBindService;
import pl.majkel.spidercore.web.zip.WebZipService;

public final class WebShooterListener implements Listener {
    private final ItemIdentityService identity;
    private final SwingController controller;
    private final WebBindService bind;
    private final WebZipService zip;
    private final WallCrawlService crawl;

    public WebShooterListener(ItemIdentityService identity, SwingController controller, WebBindService bind,
                              WebZipService zip, WallCrawlService crawl) {
        this.identity = identity;
        this.controller = controller;
        this.bind = bind;
        this.zip = zip;
        this.crawl = crawl;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        // Vanilla predicts no block interaction for right-click air and marks that result DENY.
        if (event.getHand() != EquipmentSlot.HAND
                || (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK)
                || event.useItemInHand() == Event.Result.DENY
                || (action == Action.RIGHT_CLICK_BLOCK && event.useInteractedBlock() == Event.Result.DENY)) {
            return;
        }
        if (!identity.isWebShooter(event.getItem())) {
            return;
        }
        if (event.getPlayer().isSneaking()) {
            controller.zipIntent(event.getPlayer());
            if (zip.tryShoot(event.getPlayer())) {
                consume(event);
            }
            return;
        }
        boolean bindHandled = bind.tryShoot(event.getPlayer());
        if (!bindHandled && !controller.canShoot(event.getPlayer())) {
            return;
        }
        consume(event);
        if (!bindHandled) {
            controller.shoot(event.getPlayer());
        }
    }

    private static void consume(PlayerInteractEvent event) {
        event.setUseItemInHand(Event.Result.DENY);
        event.setUseInteractedBlock(Event.Result.DENY);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (crawl.release(event.getPlayer()) || zip.release(event.getPlayer()) || controller.release(event.getPlayer())) {
            event.setCancelled(true);
        }
    }
}
