package pl.majkel.spidercore.item;

import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ItemIdentityServiceTest {
    private final ItemIdentityService identity = new ItemIdentityService();
    private final ItemStack stack = mock(ItemStack.class);
    private final ItemMeta meta = mock(ItemMeta.class);
    private final PersistentDataContainer data = mock(PersistentDataContainer.class);

    @BeforeEach
    void stubStack() {
        when(stack.getItemMeta()).thenReturn(meta);
        when(meta.getPersistentDataContainer()).thenReturn(data);
    }

    @Test
    void recognizesOnlyThePdcEvenWithDifferentNameAndLoreAndNoModel() {
        when(data.has(ItemIdentityService.ITEM_ID, PersistentDataType.STRING)).thenReturn(true);
        when(data.get(ItemIdentityService.ITEM_ID, PersistentDataType.STRING)).thenReturn("web_shooter");
        when(data.has(ItemIdentityService.ITEM_VERSION, PersistentDataType.INTEGER)).thenReturn(true);
        when(data.get(ItemIdentityService.ITEM_VERSION, PersistentDataType.INTEGER)).thenReturn(1);
        when(meta.customName()).thenReturn(Component.text("Renamed"));
        when(meta.lore()).thenReturn(List.of(Component.text("Changed lore")));

        assertTrue(identity.isWebShooter(stack));
        verify(stack, never()).getType();
        verify(meta, never()).customName();
        verify(meta, never()).lore();
        verify(meta, never()).getItemModel();
    }

    @Test
    void rejectsMissingOrWrongIdentityAndUnsupportedVersion() {
        assertFalse(identity.isWebShooter(null));
        assertFalse(identity.isWebShooter(stack));
        when(data.has(ItemIdentityService.ITEM_ID, PersistentDataType.STRING)).thenReturn(true);
        when(data.get(ItemIdentityService.ITEM_ID, PersistentDataType.STRING)).thenReturn("different_item");
        assertFalse(identity.isWebShooter(stack));

        when(data.get(ItemIdentityService.ITEM_ID, PersistentDataType.STRING)).thenReturn("web_shooter");
        assertFalse(identity.isWebShooter(stack));
        when(data.has(ItemIdentityService.ITEM_VERSION, PersistentDataType.INTEGER)).thenReturn(true);
        when(data.get(ItemIdentityService.ITEM_VERSION, PersistentDataType.INTEGER)).thenReturn(2);
        assertFalse(identity.isWebShooter(stack));
    }
}
