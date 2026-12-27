package me.stormgrizli.stormcoreplugin.menu;

import me.stormgrizli.stormcoreplugin.dialog.gui.StormGuiHolder;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;

/** Dispatches clicks in {@link Menu}s. Item movement is already blocked by GuiProtectionListener. */
public final class MenuListener implements Listener {

    private final JavaPlugin plugin;

    public MenuListener(final JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
    }

    @EventHandler
    public void onClick(final InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Menu menu)) {
            return;
        }
        event.setCancelled(true);
        if (!StormGuiHolder.isMenuClick(event) || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        final int slot = event.getRawSlot();
        // Run next tick: opening another inventory inside the click event is unsafe.
        plugin.getServer().getScheduler().runTask(plugin, () -> menu.click(player, slot, event.getClick()));
    }
}
