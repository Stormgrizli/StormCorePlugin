package me.stormgrizli.stormcoreplugin.dialog.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

public final class DialogLibraryConfirmHolder implements StormGuiHolder {
    private final String sequenceId;
    private final int returnPage;
    private Inventory inventory;

    public DialogLibraryConfirmHolder(final String sequenceId, final int returnPage) {
        this.sequenceId = sequenceId;
        this.returnPage = returnPage;
    }

    public String getSequenceId() {
        return sequenceId;
    }

    public int getReturnPage() {
        return returnPage;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    void setInventory(final Inventory inventory) {
        this.inventory = inventory;
    }
}