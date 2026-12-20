package pl.majkel.spidercore.item;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.majkel.spidercore.config.ConfigManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebShooterFactoryTest {
    @TempDir
    Path folder;

    @Test
    void createsCarrotOnAStickWithAdventureNameModelAndVersionedPdc() throws IOException {
        var config = configuration();
        var stack = mock(ItemStack.class);
        var meta = mock(ItemMeta.class);
        var data = mock(PersistentDataContainer.class);
        when(stack.getItemMeta()).thenReturn(meta);
        when(meta.getPersistentDataContainer()).thenReturn(data);
        when(stack.setItemMeta(meta)).thenReturn(true);

        var factory = new WebShooterFactory(config, new ItemIdentityService(), material -> {
            assertEquals(Material.CARROT_ON_A_STICK, material);
            return stack;
        });

        assertSame(stack, factory.createWebShooter());
        var messages = config.current().messages();
        verify(meta).customName(Component.text(messages.render("item-name", Map.of())).decoration(TextDecoration.ITALIC, false));
        verify(meta).lore(List.of(Component.text(messages.render("item-lore", Map.of())).decoration(TextDecoration.ITALIC, false)));
        verify(meta).setItemModel(new NamespacedKey("spidercore", "web_shooter"));
        verify(data).set(new NamespacedKey("spidercore", "item_id"), PersistentDataType.STRING, "web_shooter");
        verify(data).set(new NamespacedKey("spidercore", "item_version"), PersistentDataType.INTEGER, 1);
        verify(stack).setItemMeta(meta);
    }

    @Test
    void failsIfMetadataCannotBeApplied() throws IOException {
        var config = configuration();
        var stack = mock(ItemStack.class);
        var meta = mock(ItemMeta.class);
        when(stack.getItemMeta()).thenReturn(meta);
        when(meta.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        var factory = new WebShooterFactory(config, new ItemIdentityService(), material -> stack);

        assertThrows(IllegalStateException.class, factory::createWebShooter);
    }

    private ConfigManager configuration() throws IOException {
        var config = new ConfigManager(folder);
        config.enable();
        return config;
    }
}
