package me.stormgrizli.stormcoreplugin.menu;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.gui.StormGuiHolder;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * A chest menu whose buttons carry their own click handler — clicks are routed
 * by slot, never by the item's rendered name.
 */
public final class Menu implements StormGuiHolder {

    @FunctionalInterface
    public interface Click {
        void handle(Player player, ClickType type);
    }

    private final Inventory inventory;
    private final Map<Integer, Click> handlers = new HashMap<>();
    private java.util.function.Consumer<Player> reopen;

    public Menu(final int rows, final String title) {
        this.inventory = Bukkit.createInventory(this, rows * 9, Lang.text(title));
    }

    public int size() {
        return inventory.getSize();
    }

    /** Last-row slot {@code column} (0..8). */
    public int bottom(final int column) {
        return size() - 9 + column;
    }

    public Menu set(final int slot, final ItemStack item, final Click click) {
        inventory.setItem(slot, item);
        if (click == null) {
            handlers.remove(slot);
        } else {
            handlers.put(slot, click);
        }
        return this;
    }

    public Menu set(final int slot, final ItemStack item) {
        return set(slot, item, null);
    }

    /** How to rebuild this screen later — /storm reopens the last remembered one. Confirm dialogs don't set it. */
    public Menu remember(final java.util.function.Consumer<Player> reopen) {
        this.reopen = reopen;
        return this;
    }

    public java.util.function.Consumer<Player> reopener() {
        return reopen;
    }

    public void open(final Player player) {
        player.openInventory(inventory);
    }

    void click(final Player player, final int slot, final ClickType type) {
        final Click click = handlers.get(slot);
        if (click != null) {
            click.handle(player, type);
        }
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
