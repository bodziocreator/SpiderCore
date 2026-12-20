package pl.majkel.spidercore.item;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import pl.majkel.spidercore.config.ConfigManager;

public final class WebShooterFactory {
    static final NamespacedKey MODEL = new NamespacedKey("spidercore", "web_shooter");

    private final ConfigManager config;
    private final ItemIdentityService identity;
    private final Function<Material, ItemStack> createItem;

    public WebShooterFactory(ConfigManager config, ItemIdentityService identity) {
        this(config, identity, ItemStack::new);
    }

    WebShooterFactory(ConfigManager config, ItemIdentityService identity, Function<Material, ItemStack> createItem) {
        this.config = config;
        this.identity = identity;
        this.createItem = createItem;
    }

    public ItemStack createWebShooter() {
        ItemStack item = createItem.apply(Material.CARROT_ON_A_STICK);
        var meta = item.getItemMeta();
        if (meta == null) {
            throw new IllegalStateException("The Web Shooter base item has no ItemMeta");
        }

        var messages = config.current().messages();
        meta.customName(text(messages.render("item-name", Map.of())));
        meta.lore(List.of(text(messages.render("item-lore", Map.of()))));
        meta.setItemModel(MODEL);
        identity.markWebShooter(meta.getPersistentDataContainer());
        if (!item.setItemMeta(meta)) {
            throw new IllegalStateException("Could not apply Web Shooter metadata");
        }
        return item;
    }

    private static Component text(String value) {
        return Component.text(value).decoration(TextDecoration.ITALIC, false);
    }
}
