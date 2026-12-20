package pl.majkel.spidercore.item;

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

public final class ItemIdentityService {
    static final NamespacedKey ITEM_ID = new NamespacedKey("spidercore", "item_id");
    static final NamespacedKey ITEM_VERSION = new NamespacedKey("spidercore", "item_version");
    private static final String WEB_SHOOTER = "web_shooter";
    private static final int WEB_SHOOTER_VERSION = 1;

    void markWebShooter(PersistentDataContainer data) {
        data.set(ITEM_ID, PersistentDataType.STRING, WEB_SHOOTER);
        data.set(ITEM_VERSION, PersistentDataType.INTEGER, WEB_SHOOTER_VERSION);
    }

    public boolean isWebShooter(ItemStack item) {
        if (item == null) {
            return false;
        }
        var meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }
        var data = meta.getPersistentDataContainer();
        return data.has(ITEM_ID, PersistentDataType.STRING)
                && WEB_SHOOTER.equals(data.get(ITEM_ID, PersistentDataType.STRING))
                && data.has(ITEM_VERSION, PersistentDataType.INTEGER)
                && Integer.valueOf(WEB_SHOOTER_VERSION).equals(data.get(ITEM_VERSION, PersistentDataType.INTEGER));
    }
}
