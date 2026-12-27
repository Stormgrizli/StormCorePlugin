package me.stormgrizli.stormcoreplugin.dialog.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** Backing holder for editing one MessageStep inside a sequence. */
public final class MessageStepEditorHolder implements StormGuiHolder {

    private final String sequenceId;
    private final int stepIndex;
    private Inventory inventory;

    public MessageStepEditorHolder(final String sequenceId, final int stepIndex) {
        this.sequenceId = sequenceId;
        this.stepIndex = stepIndex;
    }

    public String getSequenceId() {
        return sequenceId;
    }

    public int getStepIndex() {
        return stepIndex;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    void setInventory(final Inventory inventory) {
        this.inventory = inventory;
    }
}