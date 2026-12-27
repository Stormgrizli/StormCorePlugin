package me.stormgrizli.stormcoreplugin.dialog.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** Backing holder for the step-list editor of one DialogSequence. */
public final class SequenceEditorHolder implements StormGuiHolder {

    private final String sequenceId;
    private int selectedIndex = -1;
    private Inventory inventory;

    public SequenceEditorHolder(final String sequenceId) {
        this.sequenceId = sequenceId;
    }

    public String getSequenceId() {
        return sequenceId;
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    public void setSelectedIndex(final int selectedIndex) {
        this.selectedIndex = selectedIndex;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    void setInventory(final Inventory inventory) {
        this.inventory = inventory;
    }
}