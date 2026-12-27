package me.stormgrizli.stormcoreplugin.dialog.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

public final class DialogLibraryListHolder implements StormGuiHolder {
    private final int page;
    private final String filter;
    private Inventory inventory;

    public DialogLibraryListHolder(final int page, final String filter) {
        this.page = page;
        this.filter = filter;
    }

    public int getPage() {
        return page;
    }

    public String getFilter() {
        return filter;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    void setInventory(final Inventory inventory) {
        this.inventory = inventory;
    }
}