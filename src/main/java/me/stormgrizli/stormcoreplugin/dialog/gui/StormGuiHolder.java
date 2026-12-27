package me.stormgrizli.stormcoreplugin.dialog.gui;

import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.InventoryHolder;

/** Marker for every StormCore menu. {@link GuiProtectionListener} locks these inventories down. */
public interface StormGuiHolder extends InventoryHolder {

    /**
     * True only for a click on one of the menu's own slots. Clicks in the player's
     * own inventory (bottom half) must never trigger menu buttons — a renamed item
     * there could otherwise "press" a button with the same name or slot number.
     */
    static boolean isMenuClick(final InventoryClickEvent event) {
        final int raw = event.getRawSlot();
        return raw >= 0 && raw < event.getView().getTopInventory().getSize();
    }
}
