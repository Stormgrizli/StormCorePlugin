package me.stormgrizli.stormcoreplugin.dialog.gui;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;

/**
 * Makes every StormCore menu read-only: no clicking items out, no shift-moving,
 * no dragging items in (dragged items used to vanish when the menu closed).
 * Runs first; the feature listeners then only react to clicks on menu slots.
 */
public final class GuiProtectionListener implements Listener {

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(final InventoryClickEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof StormGuiHolder) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(final InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof StormGuiHolder) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMove(final InventoryMoveItemEvent event) {
        if (event.getDestination().getHolder() instanceof StormGuiHolder || event.getSource().getHolder() instanceof StormGuiHolder) {
            event.setCancelled(true);
        }
    }
}
